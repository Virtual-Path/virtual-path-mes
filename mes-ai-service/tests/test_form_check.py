"""Tests for deterministic basic-data form checks."""
from src.services.form_check import (
    ENTITY_TYPES,
    build_llm_prompt,
    check_form,
)


def _levels(result):
    return {issue["field"]: issue["level"] for issue in result["issues"]}


def test_supported_entity_types():
    assert {"material", "bom", "bomItem", "productionLine", "workstation",
            "inventoryInit", "inventoryAdjust"} <= ENTITY_TYPES


def test_valid_material_passes():
    result = check_form("material", {
        "materialCode": "RAW-001",
        "materialName": "Aluminium plate 6061",
        "materialType": "RAW",
        "unit": "kg",
        "spec": "1200x800x2mm",
        "defaultPrice": 85.5,
        "minStock": 50,
        "maxStock": 500,
        "status": "ACTIVE",
        "description": "Verified raw material",
    })
    assert result["status"] == "pass"
    assert result["score"] == 100
    assert result["issues"] == []


def test_material_cross_field_and_legacy_type_errors():
    result = check_form("material", {
        "materialCode": "RAW 001",
        "materialName": "test",
        "materialType": "半成品",
        "unit": "kg",
        "defaultPrice": -1,
        "minStock": 100,
        "maxStock": 10,
    })
    levels = _levels(result)
    assert result["status"] == "error"
    assert levels["materialCode"] == "error"
    assert levels["materialType"] == "error"
    assert levels["defaultPrice"] == "error"
    assert levels["maxStock"] == "error"
    assert levels["materialName"] == "warning"


def test_bom_and_bom_item_checks():
    bom = check_form("bom", {
        "bomCode": "BOM 001",
        "bomName": "Phone shell",
        "productId": "8",
        "productQuantity": 0,
        "version": "release-one",
        "status": "PUBLISHED",
    }, {"productType": "SEMI", "itemCount": 0})
    levels = _levels(bom)
    assert levels["bomCode"] == "error"
    assert levels["productQuantity"] == "error"
    assert levels["version"] == "warning"
    assert levels["productId"] == "warning"
    assert levels["status"] == "warning"

    item = check_form("bomItem", {
        "materialId": "3",
        "quantity": 2,
        "unit": "kg",
        "scrapRate": 120,
        "sequence": 1.5,
    }, {"materialUnit": "pcs", "existingMaterialIds": ["3"]})
    item_levels = _levels(item)
    assert item_levels["scrapRate"] == "error"
    assert item_levels["unit"] == "warning"
    assert item_levels["materialId"] == "warning"
    assert item_levels["sequence"] == "warning"


def test_production_line_and_workstation_checks():
    line = check_form("productionLine", {
        "lineCode": "LINE 001",
        "lineName": "A",
        "status": "SHUTDOWN",
    })
    line_levels = _levels(line)
    assert line_levels["lineCode"] == "error"
    assert line_levels["lineName"] == "warning"
    assert line_levels["status"] == "error"

    station = check_form("workstation", {
        "workstationCode": "WS-001",
        "workstationName": "Station 1",
        "productionLineId": "1",
        "status": "IDLE",
        "capacityPerHour": 0,
        "isBottleneck": 1,
    })
    station_levels = _levels(station)
    assert station_levels["capacityPerHour"] == "warning"
    assert station_levels["isBottleneck"] == "warning"


def test_inventory_checks():
    init = check_form("inventoryInit", {
        "warehouse": "主仓库",
        "batchNo": "INIT BATCH",
        "quantity": 10,
    }, {"hasDuplicate": True})
    init_levels = _levels(init)
    assert init_levels["warehouse"] == "error"
    assert init_levels["batchNo"] == "warning"

    adjust = check_form("inventoryAdjust", {
        "mode": "out",
        "amount": 95,
        "remark": "",
    }, {"availableQuantity": 90})
    adjust_levels = _levels(adjust)
    assert adjust_levels["amount"] == "error"
    assert adjust_levels["remark"] == "info"


def test_invalid_entity_type_raises():
    try:
        check_form("unknown", {})
    except ValueError as exc:
        assert "unsupported entity_type" in str(exc)
    else:
        raise AssertionError("expected ValueError")


def test_llm_prompt_contains_bounded_payload_and_locale():
    data = {"materialCode": "RAW-001", "materialName": "x" * 5000}
    issues = check_form("material", data)["issues"]
    zh = build_llm_prompt("material", data, {}, issues, "zh-CN")
    en = build_llm_prompt("material", data, {}, issues, "en-US")
    assert "PAYLOAD:" in zh and "中文" in zh
    assert "English" in en
    assert len(zh) < 4000
