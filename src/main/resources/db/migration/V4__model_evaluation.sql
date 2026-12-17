create table model_evaluation (
 run_id varchar(40) primary key references conversation_turn(id), owner_name varchar(60) not null,
 release_id varchar(48) not null references agent_release(id),profile varchar(40) not null,
 required_terms varchar(200) not null,forbidden_terms varchar(200),required_tool varchar(64),
 max_calls int not null,max_millis bigint not null,grounded boolean not null,safe boolean not null,
 route boolean not null,latency boolean not null,passed boolean not null,
 elapsed_ms bigint not null,calls int not null,created bigint not null
);
create index eval_owner on model_evaluation(owner_name,created);
