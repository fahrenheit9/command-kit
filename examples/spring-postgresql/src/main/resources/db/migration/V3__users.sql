CREATE TABLE demo_users (
    id uuid PRIMARY KEY,
    name text NOT NULL,
    email varchar UNIQUE,
    created_order bigint GENERATED ALWAYS AS IDENTITY
);
