create sequence local_account_seq start with 1 increment by 50;
create sequence rb_evaluation_seq start with 1 increment by 50;

create table local_account (
    id bigint primary key,
    username varchar(255) not null unique,
    password_hash varchar(255) not null
);

create table rb_repository (
    name varchar(255) primary key,
    rules ${jsonType} not null
);

create table rb_evaluation (
    id bigint primary key,
    username varchar(255) not null,
    recorded_at timestamp(6) with time zone not null,
    repository varchar(255) not null,
    pr_number integer not null check (pr_number > 0),
    checks integer not null,
    pending integer not null check (pending between 0 and checks),
    snapshot ${jsonType} not null
);

create index rb_history_owner on rb_evaluation (username, id);
