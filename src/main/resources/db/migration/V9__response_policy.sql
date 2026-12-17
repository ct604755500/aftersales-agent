create table response_policy (
 id int primary key,revision int not null,accept_hours int not null,contact_hours int not null,
 default_hours int not null,visit_hours int not null,working_days boolean not null,holidays varchar(1500) not null,
 updated_by varchar(60) not null,updated bigint not null
);
create table response_clock (
 claim_id varchar(40) primary key references claim(id),accept_by bigint,contact_by bigint,
 pause_at bigint,resume_due bigint,accepted boolean not null,contacted boolean not null
);
insert into response_clock select c.id,s.opened+7200000,s.opened+28800000,null,null,c.state<>'待受理',false
 from claim c join service_case s on c.case_id=s.id where c.due_at is not null;
create index accept_watch on response_clock(accept_by);
create index contact_watch on response_clock(contact_by);
