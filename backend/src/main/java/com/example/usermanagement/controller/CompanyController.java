package com.example.usermanagement.controller;

import com.example.usermanagement.model.Company;
import com.example.usermanagement.model.UserProfile;
import com.example.usermanagement.permission.RequirePermission;
import com.example.usermanagement.repository.CompanyRepository;
import com.example.usermanagement.repository.UserProfileRepository;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;
import org.springframework.transaction.annotation.Transactional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Collection;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/company")
public class CompanyController {

    private static final Logger log = LoggerFactory.getLogger(CompanyController.class);

    private final CompanyRepository companyRepository;
    private final UserProfileRepository userProfileRepository;

    public CompanyController(CompanyRepository companyRepository, UserProfileRepository userProfileRepository) {
        this.companyRepository = companyRepository;
        this.userProfileRepository = userProfileRepository;
    }

    private boolean isAdmin(Jwt jwt) {
        Map<String, Object> realmAccess = jwt.getClaimAsMap("realm_access");
        if (realmAccess != null && realmAccess.get("roles") instanceof Collection<?> roles) {
            return roles.contains("ADMIN");
        }
        return false;
    }

    @GetMapping
    @PreAuthorize("hasAnyRole('EMPLOYER', 'ADMIN')")
    @RequirePermission("api.company.read")
    @Transactional(readOnly = true)
    public ResponseEntity<Company> getMyCompany(@AuthenticationPrincipal Jwt jwt) {
        var userOpt = userProfileRepository.findByKeycloakId(jwt.getSubject());
        if (userOpt.isEmpty()) {
            if (isAdmin(jwt)) {
                return ResponseEntity.noContent().build();
            }
            throw new RuntimeException("User not found");
        }
        UserProfile user = userOpt.get();
        if (user.getCompany() == null) {
            if (isAdmin(jwt) || "ADMIN".equals(user.getRole())) {
                return ResponseEntity.noContent().build();
            }
            return ResponseEntity.notFound().build();
        }
        return ResponseEntity.ok(user.getCompany());
    }

    @GetMapping("/all")
    @PreAuthorize("hasRole('ADMIN')")
    @RequirePermission("api.company.all.list")
    @Transactional(readOnly = true)
    public ResponseEntity<List<Company>> getAllCompanies() {
        return ResponseEntity.ok(companyRepository.findAll());
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAnyRole('EMPLOYER', 'ADMIN')")
    @RequirePermission("api.company.read-by-id")
    @Transactional(readOnly = true)
    public ResponseEntity<Company> getCompanyById(@PathVariable Long id, @AuthenticationPrincipal Jwt jwt) {
        Company company = companyRepository.findById(id).orElse(null);
        if (company == null) {
            return ResponseEntity.notFound().build();
        }

        if (isAdmin(jwt)) {
            return ResponseEntity.ok(company);
        }

        UserProfile user = userProfileRepository.findByKeycloakId(jwt.getSubject()).orElse(null);
        if (user == null || user.getCompany() == null || !user.getCompany().getId().equals(id)) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).build();
        }

        return ResponseEntity.ok(company);
    }

    @PutMapping
    @PreAuthorize("hasAnyRole('EMPLOYER', 'ADMIN')")
    @RequirePermission("api.company.update")
    @Transactional
    public ResponseEntity<?> saveCompany(@AuthenticationPrincipal Jwt jwt, @RequestBody Company companyDetails) {
        try {
            if (companyDetails.getName() == null || companyDetails.getName().isBlank()) {
                return ResponseEntity.badRequest().body(Map.of("error", "Company name is required"));
            }

            UserProfile user = userProfileRepository.findByKeycloakId(jwt.getSubject())
                    .orElseGet(() -> {
                        UserProfile created = new UserProfile();
                        created.setKeycloakId(jwt.getSubject());
                        created.setEmail(jwt.getClaimAsString("email"));
                        created.setRole(isAdmin(jwt) ? "ADMIN" : "EMPLOYER");
                        log.info("Creating missing profile row for subject {}", jwt.getSubject());
                        return created;
                    });

            Company company = user.getCompany();
            if (company == null) {
                company = new Company();
            }
            company.setName(companyDetails.getName());
            company.setAddress(companyDetails.getAddress());
            company = companyRepository.save(company);

            user.setCompany(company);
            userProfileRepository.save(user);

            return ResponseEntity.ok(company);
        } catch (Exception e) {
            log.error("Saving company failed for subject {}: {}", jwt.getSubject(), e.getMessage(), e);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                    .body(Map.of("error", "Could not save company: " + e.getMessage()));
        }
    }
}