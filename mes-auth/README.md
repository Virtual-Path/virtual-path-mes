**English** | [简体中文](README.zh-CN.md)

# mes-auth — Authentication & Authorization Service

Unified service for user authentication, role permissions, and menu management (RBAC model).

## Features

- **Login/Registration**: BCrypt password verification, issues JWT (HS256/384/512 determined by key length)
- **Login Protection**: Redis failure counter + blacklist (5 failures within 5 minutes locks for 10 minutes); tokens are blacklisted on logout/password change
- **User Management**: Create/update (passwords encrypted with BCrypt)/list/role assignment
- **Role Permissions**: Role CRUD, permission assignment (permission cache is cleared immediately after assignment)
- **Menu Management**: Menus filtered by the current user's permission codes (ADMIN sees all), admin CRUD
- **Permission Code Query**: `/auth/user/permissions` (data source for the frontend `v-permission` directive)

## Tech Stack

Spring Boot 3.3.13 · MyBatis-Plus · Druid · Redis · jjwt · Knife4j

## Port

`8081`

## Core Endpoints

| Method | Path | Description | Authorization |
|------|------|------|------|
| POST | `/auth/login` | Login (returns token + user info) | Whitelist |
| POST | `/auth/register` | Register | Whitelist |
| GET | `/auth/info` | Current user info | Bearer |
| GET | `/auth/user/list` | User list | ADMIN |
| POST/PUT/DELETE | `/auth/user` | Create/update/delete user | ADMIN |
| GET | `/auth/menu/user` | Current user menus | Bearer |
| GET/POST/PUT/DELETE | `/auth/menu*` | Menu management | ADMIN |
| GET | `/auth/role/list` | Role list | Bearer |
| PUT | `/auth/role/{id}/permissions` | Assign permissions | ADMIN |
| GET | `/auth/permission/list` | Permission code list | ADMIN |
| GET | `/auth/user/permissions` | Current user permission codes | Bearer |

## Configuration

```yaml
jwt:
  secret: ${JWT_SECRET:}     # Required; automatically read from the root .env
```

## Directory Structure

```
src/main/java/com/mes/auth/
├── AuthApplication.java
├── controller/   # Auth/User/Role/Menu/Permission controllers
├── service/      # AuthService (login/registration/blacklist)
└── mapper/       # UserMapper etc.
```

## Related Documentation

- [Database Design (sys_user/sys_role/sys_permission/sys_menu)](../docs/DATABASE.md)
- [Security Design](../SECURITY.md)

*Last updated: 2026-08-15*
