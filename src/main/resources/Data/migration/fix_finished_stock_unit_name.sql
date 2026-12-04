-- ===================================
-- 修复成品库存计量单位（库存中显示为委托单位/医院名称的问题）
-- 背景：preparation.unit_name、production_plan.unit_name 存的是委托单位/制剂所属单位（医院名称），
--       此前成品入库自动生成明细时误取 preparation.unit_name 写入 unit_name，
--       导致 stock / stock_in_detail / stock_out_detail 中成品行的“计量单位”显示为医院名称。
-- 规则：成品计量单位以制剂工序模板「包装」工序（process_type.process_code = 'PACKAGING'）
--       配置的计量单位为准（如 盒）。
-- 范围：仅修正成品（item_type = 'preparation'）且 unit_name 非空、又不是 unit 表中已登记
--       计量单位的行；已正确与空值的行不做改动。按制剂编码关联主数据（出库明细的 item_id 可能为空）。
--       语句幂等，可重复执行。
-- ===================================

-- 1) 库存批次
UPDATE `stock` s
JOIN `preparation` p ON p.preparation_code = s.item_code AND p.is_deleted = 0
JOIN `preparation_process_template` t ON t.preparation_id = p.preparation_id AND t.is_deleted = 0
JOIN `process_type` pt ON pt.process_id = t.process_type_id AND pt.process_code = 'PACKAGING'
JOIN `unit` u ON u.unit_id = t.unit_id AND u.is_deleted = 0
LEFT JOIN `unit` cu ON cu.unit_name = s.unit_name AND cu.is_deleted = 0
SET s.unit_name = u.unit_name
WHERE s.item_type = 'preparation'
  AND s.unit_name IS NOT NULL AND s.unit_name <> ''
  AND cu.unit_id IS NULL;

-- 2) 入库明细
UPDATE `stock_in_detail` d
JOIN `preparation` p ON p.preparation_code = d.item_code AND p.is_deleted = 0
JOIN `preparation_process_template` t ON t.preparation_id = p.preparation_id AND t.is_deleted = 0
JOIN `process_type` pt ON pt.process_id = t.process_type_id AND pt.process_code = 'PACKAGING'
JOIN `unit` u ON u.unit_id = t.unit_id AND u.is_deleted = 0
LEFT JOIN `unit` cu ON cu.unit_name = d.unit_name AND cu.is_deleted = 0
SET d.unit_name = u.unit_name
WHERE d.item_type = 'preparation'
  AND d.unit_name IS NOT NULL AND d.unit_name <> ''
  AND cu.unit_id IS NULL;

-- 3) 出库明细
UPDATE `stock_out_detail` d
JOIN `preparation` p ON p.preparation_code = d.item_code AND p.is_deleted = 0
JOIN `preparation_process_template` t ON t.preparation_id = p.preparation_id AND t.is_deleted = 0
JOIN `process_type` pt ON pt.process_id = t.process_type_id AND pt.process_code = 'PACKAGING'
JOIN `unit` u ON u.unit_id = t.unit_id AND u.is_deleted = 0
LEFT JOIN `unit` cu ON cu.unit_name = d.unit_name AND cu.is_deleted = 0
SET d.unit_name = u.unit_name
WHERE d.item_type = 'preparation'
  AND d.unit_name IS NOT NULL AND d.unit_name <> ''
  AND cu.unit_id IS NULL;
