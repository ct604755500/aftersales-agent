create table ontology_head (
    singleton integer primary key check (singleton = 1),
    revision bigint not null
);
insert into ontology_head(singleton, revision) values (1, 0);

create table ontology_change (
    id varchar(36) primary key,
    base_revision bigint not null,
    draft_revision integer not null,
    category varchar(12) not null check (category in ('RELATION','STATE')),
    item_key varchar(100) not null,
    before_json text,
    proposed_json text not null,
    reason varchar(500) not null,
    author varchar(60) not null,
    created bigint not null,
    status varchar(12) not null check (status in ('DRAFT','PENDING','REJECTED','PUBLISHED')),
    submitted bigint,
    reviewer varchar(60),
    opinion varchar(500),
    decided bigint,
    published_revision bigint unique,
    check (reviewer is null or reviewer <> author),
    check ((status = 'PUBLISHED') = (published_revision is not null))
);
create index ontology_items on ontology_change(category, item_key, published_revision);
create index ontology_queue on ontology_change(status, created);
