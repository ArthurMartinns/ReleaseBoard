alter table rb_evaluation add column github_change varchar(20);
create table rb_github_job (
  delivery varchar(90) primary key,
  binding varchar(450) not null,
  pr integer not null,
  attempts integer not null default 0,
  due bigint not null,
  finished bigint
);
create index rb_job_ready on rb_github_job(finished, due);
create table rb_check_result (
  binding varchar(450) not null,
  pr integer not null,
  sha varchar(64) not null,
  conclusion varchar(30) not null,
  summary varchar(500) not null,
  primary key(binding,pr)
);
