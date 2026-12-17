-- 首次提交的设备线索不随客服补核而改变。存量已补核订单由受理事件还原。
alter table service_case add column submitted_device varchar(40);
update service_case set submitted_device=device
 where device is not null and not exists (
   select 1 from claim c join case_event e on c.id=e.claim_id
    where c.case_id=service_case.id and e.action='补核订单'
 );
