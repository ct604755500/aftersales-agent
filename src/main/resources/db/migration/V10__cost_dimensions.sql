alter table invocation add column department varchar(80);
alter table invocation add column model_name varchar(128);
create index version_cost on conversation_turn(release_id,created);
