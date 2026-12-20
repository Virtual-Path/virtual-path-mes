**English** | [简体中文](README.zh-CN.md)

# mes-quality — Quality Service

Quality inspection records, non-conforming product management, and end-to-end traceability.

## Features

- **Quality Inspection Records**: Create (inspection type/result parameter validation), paginated query, pass/fail judgment (reason required), delete
- **Inspection Types**: IPQC (first article inspection) / FQC (final inspection) / OQC (outgoing inspection); results: PASSED / FAILED / REWORK
- **End-to-end Traceability**: Query the process chain by SN (operator / material batch / device / parameter snapshot timeline)

## Tech Stack

Spring Boot 3.3.13 · MyBatis-Plus · Druid · Kafka (quality inspection events) · Knife4j

## Port

`8084`

## Core Endpoints

| Method | Path | Description | Permission |
|------|------|------|------|
| GET | `/quality/record/page` | Paginated query (type/result/keyword) | quality:view |
| GET | `/quality/record/{id}` | Record details | quality:view |
| POST | `/quality/record` | Create quality inspection record | quality:create |
| POST | `/quality/record/{id}/pass` | Mark as passed | quality:create |
| POST | `/quality/record/{id}/fail?reason=` | Mark as failed (reason required) | quality:create |
| DELETE | `/quality/record/{id}` | Delete record | quality:delete |
| GET | `/quality/trace/{sn}` | Full-process traceability by SN | quality:view |

## Related Tables

`qms_quality_record` · `qms_traceability`

## Related Documentation

- [Database Design](../docs/DATABASE.md)
- [AI Assistant Quality Scenarios (defect trends / defect localization)](../mes-ai-service/README.md)

*Last updated: 2026-08-15*
