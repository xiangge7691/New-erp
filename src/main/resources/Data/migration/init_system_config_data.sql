-- ===================================
-- 系统配置模块·默认配置项初始化
-- 分组 config_group 存业务模块（库存管理/设备管理/人员管理/生产管理/质量管理/采购管理/制剂管理/系统管理），
-- 配置页按该字段分组与筛选
-- 说明：INSERT IGNORE 幂等；已存在（含被管理员修改过）的配置不会被覆盖
-- ===================================

INSERT IGNORE INTO `system_config`
  (`config_key`, `config_value`, `config_name`, `config_group`, `value_type`, `remark`, `status`, `is_deleted`, `version`)
VALUES
  ('dashboard.expiry.stock.days',          '30', '库存效期提醒天数',     '库存管理', 'int', '首页库存有效期临近/已过期的提醒范围（天）', 1, 0, 0),
  ('dashboard.expiry.equipment.device.days',     '30', '设备管理维保提醒天数',     '设备管理',     'int', '首页设备管理（生产设备、压力容器）下次维保临近的提醒范围（天）', 1, 0, 0),
  ('dashboard.expiry.equipment.instrument.days', '30', '仪器管理维保提醒天数',     '仪器管理',     'int', '首页仪器管理（仪器仪表、计量器具）下次维保临近的提醒范围（天）', 1, 0, 0),
  ('dashboard.expiry.equipment.facility.days',   '30', '公共设施管理维保提醒天数', '公共设施管理', 'int', '首页公共设施管理（公共设施/设施、检验设备）下次维保临近的提醒范围（天）', 1, 0, 0),
  ('dashboard.expiry.healthCert.days',     '30', '人员健康证提醒天数',   '人员管理', 'int', '首页人员健康证到期的提醒范围（天）', 1, 0, 0),
  ('dashboard.expiry.personnelCert.days',  '30', '人员证书提醒天数',     '人员管理', 'int', '首页人员证书到期的提醒范围（天）', 1, 0, 0),
  ('dashboard.expiry.disinfection.days',   '30', '环境消毒提醒天数',     '生产管理', 'int', '首页车间下次消毒临近的提醒范围（天）', 1, 0, 0),
  ('dashboard.expiry.organization.days',   '30', '机构证照提醒天数',     '系统管理', 'int', '首页机构许可证到期的提醒范围（天）', 1, 0, 0),
  ('dashboard.expiry.cleaning.days',       '30', '清洁提醒天数',         '生产管理', 'int', '首页/清洁提醒接口的清洁到期提醒范围（天）', 1, 0, 0),
  ('dashboard.expiry.supplierAudit.days',  '30', '供应商审核提醒天数',   '采购管理', 'int', '供应商审核到期提醒范围（天）', 1, 0, 0),
  ('dashboard.expiry.training.days',       '30', '培训提醒天数',         '人员管理', 'int', '培训到期提醒范围（天）', 1, 0, 0),
  ('dashboard.expiry.verification.days',   '30', '验证提醒天数',         '质量管理', 'int', '验证到期提醒范围（天）', 1, 0, 0),
  ('dashboard.expiry.retainedSample.days', '30', '留样到期提醒天数',     '质量管理', 'int', '首页留样期限临近/已到期的提醒范围（天）', 1, 0, 0),
  ('dashboard.expiry.approval.days',       '30', '批件过期提醒天数',     '制剂管理', 'int', '首页制剂批件过期临近/已过期的提醒范围（天）', 1, 0, 0);

-- 成品库存预警相关配置
INSERT IGNORE INTO `system_config`
  (`config_key`, `config_value`, `config_name`, `config_group`, `value_type`, `remark`, `status`, `is_deleted`, `version`)
VALUES
  ('dashboard.finishedStock.avgMonths',      '3',  '成品月均出库统计月数', '库存管理', 'int', '成品库存预警：自动计算月平均出库量的回溯完整自然月数（默认3）', 1, 0, 0),
  ('dashboard.finishedStock.warningMonths',  '3',  '成品库存预警月数',     '库存管理', 'int', '成品库存预警：可用库存可支撑月数低于该值时提醒生产（默认3）', 1, 0, 0),
  ('dashboard.finishedStock.nearExpiryDays', '90', '成品近效期天数',       '库存管理', 'int', '成品库存预警：有效期在该天数内的批次视为近效期，可选择剔除（默认90）', 1, 0, 0);
