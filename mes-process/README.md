**English** | [简体中文](README.zh-CN.md)

# mes-process — Process Service

Versioned management of process templates, process parameters, and operation steps.

## Features

- **Process Templates**: Create (unique code) / update / paginated query / copy as draft / publish / delete
- **Version Management**: Optimistic locking (`version`); published templates cannot be modified directly (copy to a new version instead)
- **Process Parameters**: Parameter name/code/value/lower and upper limits/unit; parameter reasonableness validation (`POST /process/template/parameter/check` compares measured values against the limits)
- **Operation Steps**: Operation definitions, ordering, and working hours

## Tech Stack

Spring Boot 3.3.13 · MyBatis-Plus · Druid · Redis · Knife4j

## Port

`8083`

## Core Endpoints

| Method | Path | Description | Permission |
|------|------|------|------|
| GET | `/process/template/page` | Paginated query | process:view |
| GET | `/process/template/{id}` | Template details | process:view |
| GET | `/process/template/{id}/detail` | Details including parameters + steps | process:view |
| POST | `/process/template` | Create | process:create |
| PUT | `/process/template/{id}` | Update | process:edit |
| POST | `/process/template/{id}/publish` | Publish | process:edit |
| POST | `/process/template/{id}/copy` | Copy as draft | process:create |
| DELETE | `/process/template/{id}` | Delete | process:edit |
| POST | `/process/template/parameter/check` | Parameter reasonableness validation | process:view |
| GET/POST | `/process/template/{id}/parameters` | List/add parameters | process:view / process:edit |
| PUT/DELETE | `/process/template/parameters/{paramId}` | Update/delete parameter | process:edit |
| GET/POST | `/process/template/{id}/steps` | List/add steps | process:view / process:edit |
| PUT/DELETE | `/process/template/steps/{stepId}` | Update/delete step | process:edit |

> Status enum: `DRAFT` (draft) / `PUBLISHED` (published)

## Related Tables

`proc_template` · `proc_parameter` · `proc_step`

## Related Documentation

- [Database Design](../docs/DATABASE.md)
- [AI Assistant Process Scenarios](../mes-ai-service/README.md)

*Last updated: 2026-12-20*
