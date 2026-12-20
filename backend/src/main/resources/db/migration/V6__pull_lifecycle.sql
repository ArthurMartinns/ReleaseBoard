alter table rb_evaluation add column github_state varchar(12)
    check (github_state in ('OPEN', 'CLOSED', 'MERGED'));
alter table rb_evaluation add column github_checked_at timestamp(6) with time zone;
