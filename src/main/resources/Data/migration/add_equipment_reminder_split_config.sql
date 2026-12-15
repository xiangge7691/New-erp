-- ===================================
-- 设备维保提醒：拆分为设备管理 / 仪器管理 / 公共设施管理三个独立提醒天数配置
-- 1) 新增三个模块维保提醒天数配置项，默认继承旧配置 dashboard.expiry.equipment.days 的值（缺失时默认 30）
-- 2) 旧配置 dashboard.expiry.equipment.days 停用并标记为旧版兼容，新代码优先读取三个新配置项
-- 说明：可重复执行；已存在的配置项（含管理员修改过的）不会被覆盖
-- ===================================

-- 读取旧配置值作为三个新配置项的初始值，保证已有自定义天数不丢失
SET @legacy_equipment_days := COALESCE(
    (SELECT NULLIF(config_value, '')
       FROM `system_config`
      WHERE config_key = 'dashboard.expiry.equipment.days'
        AND is_deleted = 0
      LIMIT 1),
    '30');

INSERT IGNORE INTO `system_config`
  (`config_key`, `config_value`, `config_name`, `config_group`, `value_type`, `remark`, `status`, `is_deleted`, `version`)
VALUES
  ('dashboard.expiry.equipment.device.days',     @legacy_equipment_days, '设备管理维保提醒天数',     '设备管理',     'int', '首页设备管理（生产设备、压力容器）下次维保临近的提醒范围（天）', 1, 0, 0),
  ('dashboard.expiry.equipment.instrument.days', @legacy_equipment_days, '仪器管理维保提醒天数',     '仪器管理',     'int', '首页仪器管理（仪器仪表、计量器具）下次维保临近的提醒范围（天）', 1, 0, 0),
  ('dashboard.expiry.equipment.facility.days',   @legacy_equipment_days, '公共设施管理维保提醒天数', '公共设施管理', 'int', '首页公共设施管理（公共设施/设施、检验设备）下次维保临近的提醒范围（天）', 1, 0, 0);

UPDATE `system_config`
   SET `status` = 0,
       `config_name` = '设备维保提醒天数（旧版兼容）',
       `remark` = '已拆分为设备管理/仪器管理/公共设施管理三个模块的维保提醒天数配置，仅作未配置新项时的兼容回退'
 WHERE `config_key` = 'dashboard.expiry.equipment.days'
   AND `is_deleted` = 0;
