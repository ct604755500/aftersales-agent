create table release_review (
 release_id varchar(48) primary key references agent_release(id),
 test_run varchar(40) not null references model_evaluation(run_id),
 applicant varchar(60) not null, submitted bigint not null,
 outcome varchar(16) not null, reviewer varchar(60), decided bigint, opinion varchar(600)
);
create index review_queue on release_review(outcome,submitted);
