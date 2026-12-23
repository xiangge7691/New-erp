-- ===================================
-- 盘点明细表新增手工添加标识列
-- 说明：盘点支持手工添加未入过库的物料明细项（盘盈新建库存行），
--       manual_add 标记该明细是否为手工添加；仅需执行一次
-- ===================================

ALTER TABLE `check_order_detail`
  ADD COLUMN `manual_add` TINYINT NOT NULL DEFAULT 0
      COMMENT '是否手工添加的物料明细：1是/0否' AFTER `unit`;
