create table rb_github_connection (
    username varchar(255) primary key references local_account(username) on delete cascade,
    github_login varchar(255) not null,
    credentials text not null,
    expires_at bigint not null
);
