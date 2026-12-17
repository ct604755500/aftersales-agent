create table equipment (
 id varchar(40) primary key, company varchar(80) not null, label varchar(100) not null,
 sale_no varchar(40) not null, site varchar(80) not null, warranty_until date not null
);
create table service_case (
 id varchar(40) primary key, device varchar(40) not null references equipment(id),
 summary varchar(1600) not null, opened bigint not null, creator varchar(60) not null,
 request_id varchar(64) not null, unique(creator, request_id)
);
create table claim (
 id varchar(40) primary key, case_id varchar(40) not null references service_case(id),
 kind varchar(30) not null, state varchar(32) not null, assignee varchar(64), revision int not null,
 due_at bigint, updated bigint not null, unique(case_id,kind)
);
create index claim_due on claim(due_at);
create index case_device on service_case(device);
create table case_event (
 seq bigint generated always as identity primary key, claim_id varchar(40) not null references claim(id),
 action varchar(40) not null, actor varchar(60) not null, note varchar(1600) not null,
 happened bigint not null, trace varchar(48) not null
);
create index events_claim on case_event(claim_id, seq);
create table job (
 id varchar(50) primary key, claim_id varchar(40) not null references claim(id),
 task varchar(40) not null, status varchar(30) not null, attempts int not null default 0,
 next_at bigint not null, detail varchar(300), external_id varchar(120)
);
create index job_ready on job(status,next_at);
create table credential (
 id varchar(40) primary key, owner_name varchar(60) not null, label varchar(60) not null, host varchar(180) not null,
 ciphertext varchar(2000) not null, active boolean not null
);
create table model_profile (
 id varchar(40) primary key, owner_name varchar(60) not null, host varchar(180) not null, model varchar(90) not null,
 price_in numeric(16,6) not null, price_out numeric(16,6) not null, quota bigint not null
);
create table invocation (
 id varchar(40) primary key, run_id varchar(40) not null, owner_name varchar(60) not null,
 profile varchar(40) not null, credential_id varchar(40) not null, status varchar(20) not null,
 input_tokens int, output_tokens int, cached int, reasoning int, cost numeric(22,9),
 created bigint not null, duration_ms bigint
);
create index usage_filter on invocation(owner_name,profile,created);
create table conversation_turn (
 id varchar(40) primary key, owner_name varchar(60) not null, session_id varchar(40) not null, agent varchar(48) not null,
 question varchar(1600) not null, answer text, intent varchar(300), device varchar(40), created bigint not null,
 duration_ms bigint, trace varchar(48), status varchar(32) not null, release_id varchar(50) not null
);
create index turns_owner on conversation_turn(owner_name,session_id,created);
create table run_step (
 seq bigint generated always as identity primary key, run_id varchar(40) not null, stage varchar(80) not null,
 outcome varchar(200) not null, elapsed_ms bigint not null, created bigint not null
);
create index steps_run on run_step(run_id);
create table agent_release (
 id varchar(48) primary key, code varchar(40) not null, revision int not null, title varchar(60) not null,
 prompt varchar(3000) not null, skill varchar(3000) not null, created bigint not null, unique(code,revision)
);
create table evaluation (
 id varchar(40) primary key, created bigint not null, cases int not null, passed int not null, details text not null
);
