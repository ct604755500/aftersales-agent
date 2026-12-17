alter table service_case add column source_claim varchar(40) references claim(id);
create table service_attachment (
 id varchar(40) primary key,claim_id varchar(40) not null references claim(id),
 category varchar(30) not null, suffix varchar(8) not null, digest varchar(64) not null,
 payload bytea not null, created bigint not null, owner_name varchar(60) not null,
 unique(claim_id,digest)
);
create table quality_report (
 report_day date primary key, created bigint not null, body text not null
);
create table knowledge_review (
 claim_id varchar(40) primary key references claim(id),
 revision int not null, status varchar(24) not null, reviewed_by varchar(60), updated bigint not null
);
create index event_time on case_event(happened);
create index service_opened on service_case(opened);
