create table app_users (
    id uuid primary key,
    name varchar(200) not null
);

create table purchase_orders (
    id uuid primary key,
    user_id uuid not null
);

create table order_outbox (
    event_id uuid primary key,
    order_id uuid not null references purchase_orders(id),
    event_type varchar(64) not null
);
