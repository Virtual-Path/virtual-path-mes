**English** | [简体中文](README.zh-CN.md)

# mes-process — Process Service

Versioned management of process templates, process parameters, and operation steps.

## Features

- **Process Templates**: Create (unique code) / update / paginated query / copy as draft / publish / delete
- **Version Management**: Optimistic locking (`version`); published templates cannot be modified directly (copy to a new version instead)
- **Process Parameters**: Parameter name/code/value/lower and upper limits/unit; parameter reasonableness validation (`/parameters/check` compares measured values against the limits)
- **Operation Steps**: Operation definitions, ordering, and working hours

## Tech Stack

Spring Boot 3.3.13 · MyBatis-Plus · Druid · Redis · Knife4j

## Port

`8083`

## Core Endpoints

| Method | Path | Description | Permission |
|------|------|------|------|
| GET | `/process/template/page` | Paginated query | process:view |
| GET | `/process/template/{id}` | Details (including parameters + steps) | process:view |
| POST | `/process/template` | Create | process:create |
| PUT | `/process/template/{id}` | Update | process:edit |
| POST | `/process/template/{id}/publish` | Publish | process:edit |
| POST | `/process/template/{id}/copy` | Copy as draft | process:create |
| DELETE | `/process/template/{id}` | Delete | process:delete |
| POST/PUT/DELETE | `/process/template/{id}/parameters` | Parameter management | process:edit/delete |
| POST/PUT/DELETE | `/process/template/{id}/steps` | Step management | process:edit/delete |
| POST | `/process/template/{id}/parameters/check` | Parameter reasonableness validation | process:view |

> Status enum: `DRAFT` (draft) / `PUBLISHED` (published)

## Related Tables

`proc_template` · `proc_parameter` · `proc_step`

## Related Documentation

- [Database Design](../docs/DATABASE.md)
- [AI Assistant Process Scenarios](../mes-ai-service/README.md)

*Last updated: 2026-08-15*
