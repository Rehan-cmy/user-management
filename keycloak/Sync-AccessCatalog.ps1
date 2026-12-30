<#
.SYNOPSIS
  Syncs keycloak-catalog\access-catalog.json into Keycloak client roles on the access-catalog client.

.DESCRIPTION
  Reads the permission catalog from keycloak-catalog\access-catalog.json (no database access).
  - Each perm:<key> client role carries five attributes: type, parentKey, description, userGrantRequired, active.
    Every role is read by name and compared with the catalog. It is updated with PUT when an attribute differs.
  - Creates the deny:<key> and grant:<key> client roles the catalog needs.
  - Adds perm: and deny: roles as composites of the realm roles ADMIN, EMPLOYER and USER.
  - Assigns grant: and deny: roles directly to the users listed in the catalog.

  Dry run by default: reads Keycloak and prints what would change, but writes nothing.
  -Apply makes the changes. -Prune (with -Apply, or in a dry run) also removes perm:, deny: and grant:
  composites and roles that are not in the catalog.
  -Verify is read-only: it prints every difference between Keycloak and the catalog and ends with
  "Keycloak matches the catalog" when there are none.

  The Keycloak master admin username and password are asked for at run time. They are never printed or saved.

.EXAMPLE
  .\Sync-AccessCatalog.ps1                  # dry run
  .\Sync-AccessCatalog.ps1 -Apply           # add and update
  .\Sync-AccessCatalog.ps1 -Apply -Prune    # also remove what is not in the catalog
  .\Sync-AccessCatalog.ps1 -Verify          # read-only comparison
#>
[CmdletBinding()]
param(
    [switch]$Apply,
    [switch]$Prune,
    [switch]$Verify,
    [string]$KeycloakUrl = 'http://localhost:8080',
    [string]$RealmName = 'user-management',
    [string]$ClientId = 'access-catalog',
    [string]$CatalogPath = (Join-Path $PSScriptRoot '..\keycloak-catalog\access-catalog.json'),
    [string[]]$RealmRoles = @('ADMIN', 'EMPLOYER', 'USER'),
    [int]$BatchSize = 50
)

$ErrorActionPreference = 'Stop'
if ($Apply -and $Verify) { throw 'Use either -Apply or -Verify, not both.' }
$script:Mode = if ($Verify) { 'VERIFY' } elseif ($Apply) { 'APPLY' } else { 'DRY RUN' }
$script:Stats = [ordered]@{
    RolesCreated      = 0
    RolesUpdated      = 0
    RolesSkipped      = 0
    RolesRemoved      = 0
    CompositesAdded   = 0
    CompositesSkipped = 0
    CompositesRemoved = 0
    UserRolesAdded    = 0
    UserRolesSkipped  = 0
    UserRowsNoUser    = 0
    Skipped           = 0
    Errors            = 0
}
$script:Diffs = 0
$script:Token = $null
$script:ClientUuid = $null
$script:ConflictResult = [pscustomobject]@{ Conflict = $true }
$script:RoleListMax = 1000
$script:RoleCache = @{}
$script:UserCache = @{}
$script:UserRoleCache = @{}
$script:AttributeNames = @('type', 'parentKey', 'description', 'userGrantRequired', 'active')

function Write-Action([string]$Message) {
    Write-Host ("  [{0}] {1}" -f $script:Mode, $Message)
}

function Write-Skip([string]$Message) {
    $script:Stats.Skipped++
    Write-Host ("  SKIP: {0}" -f $Message) -ForegroundColor Yellow
}

function Write-Fail([string]$Message) {
    $script:Stats.Errors++
    Write-Host ("  ERROR: {0}" -f $Message) -ForegroundColor Red
}

function Write-Difference([string]$Message) {
    $script:Diffs++
    Write-Host ("  DIFF: {0}" -f $Message) -ForegroundColor Magenta
}

# Role names contain a colon (perm:<key>), so every name in a URL path goes through this.
function ConvertTo-UrlSegment([string]$Value) {
    return [uri]::EscapeDataString($Value)
}

function Get-StatusCode($ErrorRecord) {
    if ($ErrorRecord.Exception.Response) {
        return [int]$ErrorRecord.Exception.Response.StatusCode
    }
    return 0
}

# Self-check: a URL must be built from strings. An object in the URL shows up as "@{".
function Assert-UrlIsText([string]$Url) {
    if ($Url.Contains('@{')) {
        throw "Internal error: URL contains an object instead of a value. Refusing to call it."
    }
}

function ConvertTo-PlainText([securestring]$SecureValue) {
    $bstr = [Runtime.InteropServices.Marshal]::SecureStringToBSTR($SecureValue)
    try {
        return [Runtime.InteropServices.Marshal]::PtrToStringBSTR($bstr)
    }
    finally {
        [Runtime.InteropServices.Marshal]::ZeroFreeBSTR($bstr)
    }
}

function Get-KeycloakToken {
    $adminUser = Read-Host -Prompt 'Keycloak master admin username'
    $adminSecret = Read-Host -Prompt 'Keycloak master admin password' -AsSecureString
    $adminSecretText = ConvertTo-PlainText $adminSecret
    $form = 'grant_type=password&client_id=admin-cli&username={0}&password={1}' -f `
        (ConvertTo-UrlSegment $adminUser), (ConvertTo-UrlSegment $adminSecretText)
    $adminSecretText = $null
    $tokenUrl = "$KeycloakUrl/realms/master/protocol/openid-connect/token"
    Assert-UrlIsText $tokenUrl
    try {
        $tokenResponse = Invoke-RestMethod -Method Post -Uri $tokenUrl `
            -ContentType 'application/x-www-form-urlencoded' -Body $form
    }
    catch {
        throw "Token request failed (HTTP $(Get-StatusCode $_)). Check the master admin username and password."
    }
    finally {
        $form = $null
    }
    return $tokenResponse.access_token
}

# Calls the Keycloak admin API. Errors name the method, the path and the HTTP status only.
# The token, the password and the headers are never included in a message.
function Invoke-Keycloak {
    param(
        [string]$Method = 'Get',
        [string]$Path,
        $Body = $null,
        [switch]$AllowNotFound,
        [switch]$AllowConflict
    )
    $verb = $Method.ToUpperInvariant()
    $adminPath = "/admin/realms/$RealmName$Path"
    $url = "$KeycloakUrl$adminPath"
    Assert-UrlIsText $url

    $params = @{
        Method  = $verb
        Uri     = $url
        Headers = @{ Authorization = "Bearer $script:Token" }
    }
    if ($null -ne $Body) {
        $params.ContentType = 'application/json'
        $params.Body = ConvertTo-Json -InputObject $Body -Depth 8 -Compress
    }
    try {
        return Invoke-RestMethod @params
    }
    catch {
        $status = Get-StatusCode $_
        if ($AllowNotFound -and $status -eq 404) { return $null }
        if ($AllowConflict -and $status -eq 409) { return $script:ConflictResult }
        if ($status -eq 0) {
            throw "$verb $adminPath failed with no HTTP response: $($_.Exception.Message)"
        }
        throw "$verb $adminPath returned HTTP $status"
    }
}

# Reads one client role by name, including its attributes. Never uses the role list.
# Returns $null on 404. Keeps the result for the composite and mapping steps.
function Get-ClientRole([string]$RoleName) {
    $roleObj = Invoke-Keycloak -Path "/clients/$script:ClientUuid/roles/$(ConvertTo-UrlSegment $RoleName)" -AllowNotFound
    if ($roleObj) { $script:RoleCache[$RoleName] = $roleObj }
    return $roleObj
}

function Test-KeycloakUser([string]$UserId) {
    if ([string]::IsNullOrWhiteSpace($UserId)) { return $false }
    if (-not $script:UserCache.ContainsKey($UserId)) {
        $userObj = Invoke-Keycloak -Path "/users/$(ConvertTo-UrlSegment $UserId)" -AllowNotFound
        $script:UserCache[$UserId] = ($null -ne $userObj)
    }
    return $script:UserCache[$UserId]
}

function Get-UserClientRoleNames([string]$UserId) {
    if (-not $script:UserRoleCache.ContainsKey($UserId)) {
        $mapped = Invoke-Keycloak -Path "/users/$(ConvertTo-UrlSegment $UserId)/role-mappings/clients/$script:ClientUuid"
        $script:UserRoleCache[$UserId] = @($mapped | ForEach-Object { $_.name })
    }
    return $script:UserRoleCache[$UserId]
}

function Read-Catalog([string]$Path) {
    if (-not (Test-Path -LiteralPath $Path)) { throw "Catalog file not found: $Path" }
    $catalog = Get-Content -LiteralPath $Path -Raw | ConvertFrom-Json
    if ($catalog.version -ne 1) { throw "Unsupported catalog version: $($catalog.version)" }
    foreach ($realmRole in $RealmRoles) {
        if (-not ($catalog.roles.PSObject.Properties.Name -contains $realmRole)) {
            throw "The catalog has no entry for realm role '$realmRole'. Refusing to sync; it would remove its composites."
        }
    }
    return $catalog
}

# The five attributes stored on each perm: role. All values are strings.
function Get-PermissionAttributes($Permission) {
    $parent = if ($Permission.parent) { [string]$Permission.parent } else { '' }
    $grant = if ($Permission.userGrantRequired) { 'true' } else { 'false' }
    $active = if ($Permission.active) { 'true' } else { 'false' }
    return [ordered]@{
        type              = @([string]$Permission.type)
        parentKey         = @($parent)
        description       = @([string]$Permission.description)
        userGrantRequired = @($grant)
        active            = @($active)
    }
}

# Value of one attribute on a role as read from Keycloak. Missing or empty counts as ''.
function Get-AttributeValue($RoleObj, [string]$AttributeName) {
    $attrs = $RoleObj.attributes
    if ($null -eq $attrs) { return '' }
    $prop = $attrs.PSObject.Properties[$AttributeName]
    if ($null -eq $prop) { return '' }
    $values = @($prop.Value)
    if ($values.Count -eq 0) { return '' }
    return [string]$values[0]
}

# The one comparison used by apply, dry run and verify.
# Returns the names of the attributes whose Keycloak value differs from the catalog.
function Get-PermissionDifferences($RoleObj, $Permission) {
    $expected = Get-PermissionAttributes $Permission
    $differences = New-Object System.Collections.Generic.List[string]
    foreach ($attr in $script:AttributeNames) {
        $have = Get-AttributeValue $RoleObj $attr
        $want = [string]$expected[$attr][0]
        if ($have -cne $want) { $differences.Add($attr) }
    }
    return ,$differences.ToArray()
}

# Role representation for POST and PUT. Attribute values are arrays of strings.
function New-RoleBody([string]$Name, [string]$Description, $Attributes, $Id = $null) {
    $body = [ordered]@{
        name        = $Name
        description = $Description
        clientRole  = $true
        containerId = $script:ClientUuid
    }
    if ($Id) { $body.id = $Id }
    if ($Attributes) { $body.attributes = $Attributes }
    return $body
}

# Adds (POST) or removes (DELETE) composites on a realm role, in batches. Falls back to one by one.
# Returns the number of composites changed.
function Invoke-CompositeChange {
    param([string]$Method, [string]$Path, $Items, [string]$RealmRole, [string]$Verb)
    $list = @($Items)
    $changed = 0
    for ($start = 0; $start -lt $list.Count; $start += $BatchSize) {
        $end = [Math]::Min($start + $BatchSize, $list.Count)
        $chunk = @($list[$start..($end - 1)])
        try {
            Invoke-Keycloak -Method $Method -Path $Path -Body $chunk | Out-Null
            $changed += $chunk.Count
            Write-Action "$Verb $($chunk.Count) composites on $RealmRole"
        }
        catch {
            # Retry one by one so a single bad role does not block the whole batch.
            foreach ($item in $chunk) {
                try {
                    Invoke-Keycloak -Method $Method -Path $Path -Body @($item) | Out-Null
                    $changed++
                    Write-Action "$Verb composite $($item.name) on $RealmRole"
                }
                catch {
                    Write-Fail "$Verb composite $($item.name) on ${RealmRole}: $($_.Exception.Message)"
                }
            }
        }
    }
    return $changed
}

# What the catalog says Keycloak should contain. Built from the JSON only.
function Get-DesiredState($Catalog) {
    $permissions = @{}
    foreach ($perm in @($Catalog.permissions)) { $permissions[[string]$perm.key] = $perm }

    $wanted = @{}
    foreach ($perm in @($Catalog.permissions)) { $wanted["perm:$($perm.key)"] = $true }
    $composites = @{}
    foreach ($realmRole in $RealmRoles) {
        $roleEntry = $Catalog.roles.$realmRole
        $list = New-Object System.Collections.Generic.List[string]
        foreach ($key in @($roleEntry.allow)) {
            if ($permissions.ContainsKey([string]$key)) { $list.Add("perm:$key") }
            else { Write-Skip "$realmRole allows '$key', which is not in the permissions list; no composite added." }
        }
        foreach ($key in @($roleEntry.deny)) {
            $wanted["deny:$key"] = $true
            $list.Add("deny:$key")
        }
        $composites[$realmRole] = @($list)
    }
    foreach ($user in @($Catalog.users)) {
        foreach ($key in @($user.allow)) { $wanted["grant:$key"] = $true }
        foreach ($key in @($user.deny)) { $wanted["deny:$key"] = $true }
    }
    return @{ Permissions = $permissions; Wanted = $wanted; Composites = $composites }
}

function Invoke-Sync($Catalog, $Desired) {
    $permissions = $Desired.Permissions
    $wanted = $Desired.Wanted

    # The role list is used only for the count and for -Prune. Comparisons read each role by name.
    Write-Host "`nClient roles on '$ClientId':"
    $listed = @(Invoke-Keycloak -Path "/clients/$script:ClientUuid/roles?first=0&max=$script:RoleListMax")
    if ($listed.Count -ge $script:RoleListMax) {
        throw "The client has $script:RoleListMax or more roles; the list limit needs raising."
    }
    $existingNames = New-Object System.Collections.Generic.HashSet[string] ([StringComparer]::Ordinal)
    foreach ($existingRole in $listed) { [void]$existingNames.Add([string]$existingRole.name) }
    Write-Host "  $($existingNames.Count) client roles exist on '$ClientId'."

    # ---- Step 1: every wanted role, read by name. Create it when missing, compare and update when present. ----
    Write-Host "`nClient roles the catalog needs:"
    foreach ($name in ($wanted.Keys | Sort-Object)) {
        try {
            $roleObj = Get-ClientRole $name
            if (-not $roleObj) {
                if (-not $Apply) {
                    Write-Action "would create client role $name"
                    $script:Stats.RolesCreated++
                    continue
                }
                if ($name.StartsWith('perm:')) {
                    $permObj = $permissions[$name.Substring(5)]
                    $createBody = New-RoleBody $name ([string]$permObj.description) (Get-PermissionAttributes $permObj)
                }
                else {
                    $createBody = New-RoleBody $name 'Synced from access-catalog.json by Sync-AccessCatalog.ps1'
                }
                $createResult = Invoke-Keycloak -Method Post -Path "/clients/$script:ClientUuid/roles" -Body $createBody -AllowConflict
                if (-not [object]::ReferenceEquals($createResult, $script:ConflictResult)) {
                    $script:Stats.RolesCreated++
                    Write-Action "created client role $name"
                    Get-ClientRole $name | Out-Null
                    continue
                }
                # 409: the role exists after all. Read it and compare it below.
                $roleObj = Get-ClientRole $name
                if (-not $roleObj) { Write-Skip "client role ${name}: create returned 409 but the role cannot be read."; continue }
                Write-Action "client role $name already exists (HTTP 409); comparing it"
            }

            if (-not $name.StartsWith('perm:')) {
                $script:Stats.RolesSkipped++
                continue
            }
            $permObj = $permissions[$name.Substring(5)]
            $differences = @(Get-PermissionDifferences $roleObj $permObj)
            if ($differences.Count -eq 0) {
                $script:Stats.RolesSkipped++
                continue
            }
            if (-not $Apply) {
                Write-Action "would update ${name}: attributes differ: $($differences -join ', ')"
                $script:Stats.RolesUpdated++
                continue
            }
            # PUT keeps the role's id and its own description; only the attributes are set.
            $putBody = New-RoleBody $name ([string]$roleObj.description) (Get-PermissionAttributes $permObj) $roleObj.id
            Invoke-Keycloak -Method Put -Path "/clients/$script:ClientUuid/roles/$(ConvertTo-UrlSegment $name)" -Body $putBody | Out-Null
            $script:Stats.RolesUpdated++
            Write-Action "updated ${name}: attributes were $($differences -join ', ')"
            Get-ClientRole $name | Out-Null
        }
        catch {
            Write-Fail "client role ${name}: $($_.Exception.Message)"
        }
    }

    # ---- Step 2: realm role composites, then removals when -Prune is set ----
    Write-Host "`nRealm role composites:"
    foreach ($realmRole in $RealmRoles) {
        try {
            $realmRoleObj = Invoke-Keycloak -Path "/roles/$(ConvertTo-UrlSegment $realmRole)" -AllowNotFound
            if (-not $realmRoleObj) {
                Write-Skip "realm role '$realmRole' not found (404); its composites were not synced."
                continue
            }
            $currentObjs = @(Invoke-Keycloak -Path "/roles-by-id/$($realmRoleObj.id)/composites/clients/$script:ClientUuid")
        }
        catch {
            Write-Skip "realm role '$realmRole': $($_.Exception.Message)"
            continue
        }
        $currentNames = @($currentObjs | ForEach-Object { [string]$_.name })
        $targets = @($Desired.Composites[$realmRole])

        $pending = New-Object System.Collections.Generic.List[string]
        foreach ($target in $targets) {
            if ($currentNames -contains $target) {
                $script:Stats.CompositesSkipped++
                continue
            }
            $pending.Add($target)
        }

        # Composites the catalog no longer wants (managed prefixes only).
        $unwanted = @($currentObjs | Where-Object {
            ([string]$_.name -match '^(perm|deny):') -and -not ($targets -contains [string]$_.name)
        })
        if ($unwanted.Count -gt 0 -and -not $Prune) {
            Write-Action "$realmRole has $($unwanted.Count) composites not in the catalog; kept (use -Prune to remove)."
        }
        if ($Prune -and $unwanted.Count -gt 0) {
            if (-not $Apply) {
                foreach ($obj in $unwanted) { Write-Action "would remove composite $($obj.name) from $realmRole" }
                $script:Stats.CompositesRemoved += $unwanted.Count
            }
            else {
                $script:Stats.CompositesRemoved += Invoke-CompositeChange -Method Delete `
                    -Path "/roles-by-id/$($realmRoleObj.id)/composites" -Items $unwanted -RealmRole $realmRole -Verb 'removed'
            }
        }

        if (-not $Apply) {
            foreach ($target in $pending) { Write-Action "would add composite $target to $realmRole" }
            $script:Stats.CompositesAdded += $pending.Count
            continue
        }

        $reps = New-Object System.Collections.Generic.List[object]
        foreach ($target in $pending) {
            if ($script:RoleCache.ContainsKey($target)) { $reps.Add($script:RoleCache[$target]) }
            else { Write-Skip "client role $target has no id; not added to $realmRole" }
        }
        if ($reps.Count -gt 0) {
            $script:Stats.CompositesAdded += Invoke-CompositeChange -Method Post `
                -Path "/roles-by-id/$($realmRoleObj.id)/composites" -Items $reps.ToArray() -RealmRole $realmRole -Verb 'added'
        }
    }

    # ---- Step 3: client roles the catalog no longer wants (-Prune only) ----
    if ($Prune) {
        Write-Host "`nClient roles not in the catalog:"
        foreach ($name in @($existingNames | Sort-Object)) {
            if ($wanted.ContainsKey($name)) { continue }
            if ($name -notmatch '^(perm|deny|grant):') { continue }
            if (-not $Apply) {
                Write-Action "would delete client role $name"
                $script:Stats.RolesRemoved++
                continue
            }
            try {
                Invoke-Keycloak -Method Delete -Path "/clients/$script:ClientUuid/roles/$(ConvertTo-UrlSegment $name)" | Out-Null
                $script:Stats.RolesRemoved++
                Write-Action "deleted client role $name"
            }
            catch {
                Write-Fail "delete client role ${name}: $($_.Exception.Message)"
            }
        }
    }

    # ---- Step 4: user role mappings from the catalog ----
    Write-Host "`nUser role mappings:"
    foreach ($user in @($Catalog.users)) {
        $userId = [string]$user.userId
        $assign = @()
        $assign += @($user.allow | ForEach-Object { "grant:$_" })
        $assign += @($user.deny | ForEach-Object { "deny:$_" })
        try {
            if (-not (Test-KeycloakUser $userId)) {
                $script:Stats.UserRowsNoUser++
                Write-Action "skip $($assign.Count) roles for ${userId}: user not in Keycloak"
                continue
            }
            $mapped = Get-UserClientRoleNames $userId
        }
        catch {
            Write-Skip "user ${userId}: $($_.Exception.Message)"
            continue
        }
        foreach ($roleName in $assign) {
            if ($mapped -contains $roleName) {
                $script:Stats.UserRolesSkipped++
                continue
            }
            if (-not $Apply) {
                Write-Action "would assign $roleName to $userId"
                $script:Stats.UserRolesAdded++
                continue
            }
            if (-not $script:RoleCache.ContainsKey($roleName)) {
                Write-Skip "client role $roleName has no id; not assigned to $userId"
                continue
            }
            try {
                Invoke-Keycloak -Method Post -Path "/users/$(ConvertTo-UrlSegment $userId)/role-mappings/clients/$script:ClientUuid" `
                    -Body @($script:RoleCache[$roleName]) | Out-Null
                $script:Stats.UserRolesAdded++
                Write-Action "assigned $roleName to $userId"
            }
            catch {
                Write-Fail "assign $roleName to ${userId}: $($_.Exception.Message)"
            }
        }
    }

    $addedLabel = if ($Apply) { 'added' } else { 'would add' }
    $removedLabel = if ($Apply) { 'removed' } else { 'would remove' }
    $updatedLabel = if ($Apply) { 'updated' } else { 'would update' }
    $createdLabel = if ($Apply) { 'created' } else { 'would create' }
    $deletedLabel = if ($Apply) { 'deleted' } else { 'would delete' }
    Write-Host "`nSummary ($script:Mode)"
    Write-Host ("  Client roles {0}:                {1}" -f $createdLabel, $script:Stats.RolesCreated)
    Write-Host ("  Client roles {0} (attributes):   {1}" -f $updatedLabel, $script:Stats.RolesUpdated)
    Write-Host ("  Client roles skipped:              {0}" -f $script:Stats.RolesSkipped)
    Write-Host ("  Client roles {0}:                {1}" -f $deletedLabel, $script:Stats.RolesRemoved)
    Write-Host ("  Realm composites {0}:           {1}" -f $addedLabel, $script:Stats.CompositesAdded)
    Write-Host ("  Realm composites skipped:          {0}" -f $script:Stats.CompositesSkipped)
    Write-Host ("  Realm composites {0}:           {1}" -f $removedLabel, $script:Stats.CompositesRemoved)
    Write-Host ("  User role mappings {0}:         {1}" -f $addedLabel, $script:Stats.UserRolesAdded)
    Write-Host ("  User role mappings skipped:        {0}" -f $script:Stats.UserRolesSkipped)
    Write-Host ("  User rows skipped (no user):       {0}" -f $script:Stats.UserRowsNoUser)
    Write-Host ("  Skipped (see SKIP lines):          {0}" -f $script:Stats.Skipped)
    Write-Host ("  Errors:                            {0}" -f $script:Stats.Errors)
    if (-not $Apply) {
        Write-Host "`nDRY RUN: nothing was changed. The counts show what -Apply would do." -ForegroundColor Yellow
    }
    if ($script:Stats.Errors -gt 0) { exit 1 }
}

# Read-only. Prints every difference between Keycloak and the catalog.
function Invoke-Verify($Catalog, $Desired) {
    $permissions = $Desired.Permissions
    $wanted = $Desired.Wanted

    Write-Host "`nPermission roles (attributes):"
    foreach ($perm in @($Catalog.permissions)) {
        $name = "perm:$($perm.key)"
        $roleObj = Get-ClientRole $name
        if (-not $roleObj) { Write-Difference "${name}: missing client role"; continue }
        $expected = Get-PermissionAttributes $perm
        foreach ($attr in @(Get-PermissionDifferences $roleObj $perm)) {
            Write-Difference "$name attribute '$attr': keycloak='$(Get-AttributeValue $roleObj $attr)' catalog='$([string]$expected[$attr][0])'"
        }
    }

    Write-Host "`nDeny and grant roles:"
    foreach ($name in ($wanted.Keys | Where-Object { $_ -notlike 'perm:*' } | Sort-Object)) {
        if (-not (Get-ClientRole $name)) { Write-Difference "${name}: missing client role" }
    }

    Write-Host "`nRealm role composites:"
    foreach ($realmRole in $RealmRoles) {
        $realmRoleObj = Invoke-Keycloak -Path "/roles/$(ConvertTo-UrlSegment $realmRole)" -AllowNotFound
        if (-not $realmRoleObj) { Write-Difference "realm role '$realmRole' does not exist"; continue }
        $currentNames = @(Invoke-Keycloak -Path "/roles-by-id/$($realmRoleObj.id)/composites/clients/$script:ClientUuid" |
            ForEach-Object { [string]$_.name })
        $targets = @($Desired.Composites[$realmRole])
        foreach ($target in $targets) {
            if ($currentNames -notcontains $target) { Write-Difference "$realmRole is missing composite $target" }
        }
        foreach ($current in $currentNames) {
            if ($current -match '^(perm|deny):' -and -not ($targets -contains $current)) {
                Write-Difference "$realmRole has composite $current, which is not in the catalog"
            }
        }
    }

    Write-Host "`nUser role mappings:"
    $catalogUsers = @{}
    foreach ($user in @($Catalog.users)) {
        $userId = [string]$user.userId
        $catalogUsers[$userId] = $true
        $desiredNames = @(@($user.allow | ForEach-Object { "grant:$_" }) + @($user.deny | ForEach-Object { "deny:$_" }))
        if (-not (Test-KeycloakUser $userId)) { Write-Difference "user ${userId}: not in Keycloak"; continue }
        $mapped = @(Get-UserClientRoleNames $userId)
        foreach ($name in $desiredNames) {
            if ($mapped -notcontains $name) { Write-Difference "user ${userId} is missing $name" }
        }
        foreach ($name in $mapped) {
            if ($name -match '^(grant|deny):' -and -not ($desiredNames -contains $name)) {
                Write-Difference "user ${userId} has $name, which is not in the catalog"
            }
        }
    }

    Write-Host "`nClient roles not in the catalog:"
    $listed = @(Invoke-Keycloak -Path "/clients/$script:ClientUuid/roles?first=0&max=$script:RoleListMax")
    if ($listed.Count -ge $script:RoleListMax) {
        throw "The client has $script:RoleListMax or more roles; the list limit needs raising."
    }
    foreach ($role in $listed) {
        $name = [string]$role.name
        if ($name -match '^(perm|deny|grant):' -and -not $wanted.ContainsKey($name)) {
            Write-Difference "client role $name is not in the catalog"
        }
    }

    Write-Host ""
    if ($script:Diffs -eq 0) {
        Write-Host 'Keycloak matches the catalog.' -ForegroundColor Green
    }
    else {
        Write-Host ("{0} differences found. Run -Apply (and -Prune for extra items) to fix them." -f $script:Diffs) -ForegroundColor Yellow
        exit 1
    }
}

try {
    Write-Host "Mode: $script:Mode   Prune: $([bool]$Prune)   Catalog: $CatalogPath"
    $catalog = Read-Catalog $CatalogPath
    Write-Host ("Catalog: {0} permissions, {1} users." -f @($catalog.permissions).Count, @($catalog.users).Count)
    $desired = Get-DesiredState $catalog

    $script:Token = Get-KeycloakToken
    Write-Host 'Keycloak token acquired.'
    $clientObj = @(Invoke-Keycloak -Path "/clients?clientId=$(ConvertTo-UrlSegment $ClientId)") |
        Where-Object { $_.clientId -eq $ClientId } | Select-Object -First 1
    if (-not $clientObj) { throw "Client '$ClientId' not found in realm '$RealmName'." }
    $script:ClientUuid = $clientObj.id

    if ($Verify) { Invoke-Verify $catalog $desired }
    else { Invoke-Sync $catalog $desired }
}
catch {
    Write-Host "FATAL: $($_.Exception.Message)" -ForegroundColor Red
    exit 1
}