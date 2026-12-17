-- 初次提交后安排可被修改，幂等核对使用不可变的首次提交数据。
create table intake_snapshot (
 case_id varchar(40) primary key references service_case(id),impact varchar(32),expected varchar(120),site varchar(150)
);
alter table enterprise_knowledge add column retired bigint;
alter table enterprise_knowledge add column retired_by varchar(60);
create index pending_bill on invocation(payer,settled_at,created);
create index contact_by_customer on customer_contact(account_id,authorized);
create index review_by_time on followup_result(happened);
