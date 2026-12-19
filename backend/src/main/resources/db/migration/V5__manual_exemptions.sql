alter table rb_evaluation add column exempted integer default 0 not null;
alter table rb_evaluation add constraint rb_evaluation_counts
    check (exempted >= 0 and pending + exempted <= checks);
