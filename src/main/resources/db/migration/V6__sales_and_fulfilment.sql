-- 只读销售投影与售后履约事实。未同步销售资料时仍可先受理问题。
create table customer_account (id varchar(48) primary key, company varchar(80) not null unique, region varchar(64) not null);
create table customer_contact (id varchar(48) primary key, account_id varchar(48) not null references customer_account(id), display_name varchar(64) not null, contact_role varchar(32) not null, authorized boolean not null);
create table sales_order (sale_no varchar(40) primary key, account_id varchar(48) not null references customer_account(id), purchased date not null, contract_no varchar(64) not null, terms varchar(600) not null, sla_hours int not null check(sla_hours>0));
create table sales_item (device varchar(40) primary key references equipment(id),sale_no varchar(40) not null references sales_order(sale_no),line_no int not null, model varchar(64) not null, amount numeric(15,2) not null check(amount>=0), delivered date,accepted date, unique(sale_no,line_no));
create table field_engineer (id varchar(48) primary key,display_name varchar(64) not null,region varchar(64) not null,capability varchar(40) not null,capacity int not null check(capacity>0),active boolean not null);
create table service_profile (case_id varchar(40) primary key references service_case(id),contact_id varchar(48) references customer_contact(id), channel varchar(20) not null,impact varchar(32) not null,site varchar(150),expected varchar(120));
create table repair_order (id varchar(48) primary key,claim_id varchar(40) not null references claim(id),engineer_id varchar(48) references field_engineer(id),stage varchar(32) not null,scheduled varchar(120),created bigint not null,finished bigint);
create index repair_lookup on repair_order(claim_id,stage);
create table repair_result (work_id varchar(48) primary key references repair_order(id), conclusion varchar(1500) not null,parts varchar(240),hours numeric(6,2),fee numeric(15,2),quote_confirmed boolean);
create table complaint_detail (claim_id varchar(40) primary key references claim(id),category varchar(24) not null, priority varchar(16) not null,level_no int not null,promise_at bigint);
create table complaint_action (id varchar(48) primary key,claim_id varchar(40) not null references claim(id),action varchar(32) not null,level_no int not null,reason varchar(1500),operator varchar(60) not null,happened bigint not null);
create table refund_decision (claim_id varchar(40) not null references claim(id),stage varchar(24) not null,reviewer varchar(60) not null,decision varchar(20) not null,opinion varchar(1500) not null,happened bigint not null,primary key(claim_id,stage));
create table refund_transfer (claim_id varchar(40) primary key references claim(id),reference_no varchar(80) not null unique,amount numeric(15,2) not null check(amount>0),channel varchar(40) not null,operator varchar(60) not null,happened bigint not null);
create table return_request (claim_id varchar(40) primary key references claim(id),requested numeric(15,2),approved numeric(15,2),replacement varchar(64),received bigint);
create table followup_result (claim_id varchar(40) not null references claim(id),revision int not null,rating int not null check(rating between 1 and 5),classification varchar(20) not null,feedback varchar(1500) not null,happened bigint not null,primary key(claim_id,revision));
create table service_notice (claim_id varchar(40) not null references claim(id),revision int not null,action varchar(48) not null,happened bigint not null,primary key(claim_id,revision,action));
create table conversation_plan(run_id varchar(40) primary key references conversation_turn(id),plan_json text not null);
-- 旧库升级时保留原申请。缺失的历史工单不伪造维修结论。
insert into service_profile select id,null,'上门','一般',null,null from service_case;
insert into repair_order(id,claim_id,stage,created) select id,id,'待调度',updated from claim where kind='维修' and state in ('待受理','处理中');
insert into complaint_detail select id,'待核实','普通',0,due_at from claim where kind='投诉';
insert into return_request(claim_id) select id from claim where kind in ('退款','换货');
create table scenario_seed (id varchar(40) primary key);
create index event_by_action on case_event(action,happened);
create index refund_time on refund_transfer(happened);
