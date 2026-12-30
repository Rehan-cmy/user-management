# User Management App - Plan

Stack:
- Frontend: Angular (standalone components, Angular Material)
- Backend: Java 17, Spring Boot 3, Spring Security (JWT resource server)
- Auth: Keycloak (Docker). Passwords are stored ONLY in Keycloak, never in our DB.
- DB: PostgreSQL for extra profile/company data only

## 1. Folder & File List
```text
user-management/
├── docker-compose.yml
├── keycloak/
│   └── realm-export.json
├── backend/
│   ├── pom.xml
│   └── src/
│       ├── main/java/com/example/usermanagement/
│       │   ├── UserManagementApplication.java
│       │   ├── config/SecurityConfig.java
│       │   ├── controller/UserController.java, CompanyController.java, AdminController.java
│       │   ├── model/UserProfile.java, Company.java
│       │   ├── repository/UserProfileRepository.java, CompanyRepository.java
│       │   └── service/KeycloakAdminService.java, UserService.java
│       └── main/resources/application.yml
└── frontend/
    ├── angular.json
    ├── package.json
    └── src/
        ├── app/
        │   ├── app.routes.ts
        │   ├── app.config.ts
        │   ├── core/auth.interceptor.ts, auth.guard.ts
        │   ├── services/api.service.ts, keycloak.service.ts
        │   └── components/
        │       ├── login/login.component.ts
        │       ├── register/register.component.ts
        │       ├── profile/profile.component.ts
        │       ├── employer-dashboard/employer-dashboard.component.ts
        │       └── admin-dashboard/admin-dashboard.component.ts
```

## 2. Backend Endpoints & Access Control
Spring Security maps Keycloak JWT realm/resource access roles (`ADMIN`, `EMPLOYER`, `USER`).

| Method | Endpoint | Description | Allowed Role |
| :--- | :--- | :--- | :--- |
| `GET` | `/api/users/me` | Get own profile (DB + Keycloak sync) | `USER`, `EMPLOYER`, `ADMIN` |
| `PUT` | `/api/users/me` | Update own profile | `USER`, `EMPLOYER`, `ADMIN` |
| `GET` | `/api/company` | View own company & employees | `EMPLOYER` |
| `PUT` | `/api/company` | Create/edit company profile | `EMPLOYER` |
| `GET` | `/api/admin/users` | List/search all users (Keycloak + DB) | `ADMIN` |
| `PUT` | `/api/admin/users/{id}/status` | Enable/disable user in Keycloak | `ADMIN` |
| `PUT` | `/api/admin/users/{id}/role` | Change user role | `ADMIN` |

## 3. Keycloak Setup (`realm-export.json`)
- **Realm**: `user-management`
- **Clients**:
  1. `springboot-backend` (Confidential, Service accounts enabled for Keycloak Admin API access)
  2. `angular-frontend` (Public SPA, redirect URIs configured)
- **Roles**: `ADMIN`, `EMPLOYER`, `USER`
- **Seed Users**:
  - `admin@test.com` (Role: `ADMIN`)
  - `employer@test.com` (Role: `EMPLOYER`)
  - `user@test.com` (Role: `USER`)

## 4. Angular Pages & Guards
- **Pages**:
  - `/login`: Keycloak OIDC login redirect / callback handler
  - `/register`: Choose role (User or Employer) + extra inputs (company name if employer), calls Backend to create DB profile + sync Keycloak role.
  - `/profile`: View/edit own profile (Name, phone, etc.)
  - `/employer`: Manage company details and view associated employees.
  - `/admin`: User table, search filter, enable/disable toggle, role dropdown.
- **Guards / Interceptors**:
  - `AuthGuard`: Checks authentication and required role (`admin`, `employer`, `user`).
  - `AuthInterceptor`: Attaches Bearer token from Keycloak session to API requests.

## Endpoints actually implemented

| Method | Endpoint | Role | Notes |
| :--- | :--- | :--- | :--- |
| `GET` | `/api/users/me` | any authenticated | Creates the DB profile on first call |
| `PUT` | `/api/users/me` | any authenticated | First name, last name, phone only |
| `POST` | `/api/users/me/registration` | any authenticated | Applies the role picked on the register page. `ADMIN` is rejected here |
| `GET` | `/api/company` | `EMPLOYER` | Own company + employees |
| `PUT` | `/api/company` | `EMPLOYER` | Create/edit own company |
| `GET` | `/api/admin/users` | `ADMIN` | Keycloak users joined with DB profile |
| `PUT` | `/api/admin/users/{id}/status?enabled=` | `ADMIN` | Enable/disable |
| `PUT` | `/api/admin/users/{id}/role?role=` | `ADMIN` | Replace realm role, mirror into DB |

## Run It

Prerequisites: Docker (for Postgres + Keycloak) and Node 18+. No global Maven or Java install beyond JDK 17 is needed; `mvnw` fetches Maven itself.

```bash
# 1. Infrastructure (first run takes ~30s for the realm import)
docker compose up -d

# 2. Backend -> http://localhost:8090
cd backend
./mvnw spring-boot:run          # Windows: .\mvnw.cmd spring-boot:run
./mvnw test                     # 9 backend tests

# 3. Frontend -> http://localhost:4200
cd frontend
npm install
npm start
```

Seed logins, password `password` for all three:

| Email | Role | Lands on |
| :--- | :--- | :--- |
| `admin@test.com` | `ADMIN` | Admin dashboard |
| `employer@test.com` | `EMPLOYER` | Employer dashboard |
| `user@test.com` | `USER` | Profile |

## Known Limits

`shortcut: the account type is chosen on the Angular register page, stashed in sessionStorage, then applied by POST /users/me/registration when Keycloak redirects back to that same page. The new realm role only reaches the JWT on the next sign-in, so a new user signs in twice to see the employer/admin UI. Replace with a custom Keycloak authenticator if one-step signup is required.`

`shortcut: nothing populates Company.employees. The model supports it and the employer dashboard lists it, but there is no invite flow to attach a user to a company. Add POST /api/company/employees taking a username when you need it.`

`shortcut: search in the admin table filters client-side over the full Keycloak user list. Send the query to /api/admin/users instead once the user count makes one request per row too slow.`

`shortcut: AdminController calls the Keycloak Admin API once per user (roles), so the list is N+1 against Keycloak. Fine for hundreds of users; batch it with a realm role-mapping bulk query beyond that.`

## 5. Build Steps (Small Order)
1. **Infrastructure**: Set up `docker-compose.yml` for PostgreSQL and Keycloak with initial realm export mount.
2. **Backend Base**: Initialize Spring Boot 3 project with PostgreSQL, Spring Data JPA, and Spring Security OAuth2 Resource Server.
3. **Backend Sync & Endpoints**: Implement Keycloak Admin Client integration, user/company entities, and role-secured controllers.
4. **Frontend Base**: Initialize Angular standalone app with Angular Material and keycloak-js adapter configuration.
5. **Frontend Views & Guards**: Implement Login, Register, Profile, Employer Dashboard, and Admin Dashboard components with proper route guards.
6. **Integration Test**: Verify end-to-end flows (Registration, Role separation, Admin user management).
