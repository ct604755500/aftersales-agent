-- 企业归属固定在受理事件上，设备可以在受理后核实。
alter table service_case add column company varchar(80);
update service_case set company=(select company from equipment where equipment.id=service_case.device);
alter table service_case alter column company set not null;
alter table service_case alter column device drop not null;
create index case_company on service_case(company,opened);
