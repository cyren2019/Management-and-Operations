-- V8: 往来单位自动编码
-- 1) 新增 COUNTERPARTY 编号规则（WL + 年份 + 4 位流水）
-- 2) 按当年已有同格式编码初始化序列，避免与历史手工编码撞号；
--    历史编码保持不变，不做回填。

insert into number_rule (biz_type, prefix, date_pattern, seq_width)
values ('COUNTERPARTY', 'WL', 'YYYY', 4)
on conflict (biz_type) do nothing;

insert into number_sequence (biz_type, period, last_value)
select 'COUNTERPARTY',
       to_char(current_date, 'YYYY'),
       coalesce(max(substring(c.code from 7)::bigint), 0)
from counterparty c
where c.code ~ ('^WL' || to_char(current_date, 'YYYY') || '[0-9]+$')
on conflict (biz_type, period) do update
    set last_value = greatest(number_sequence.last_value, excluded.last_value);
