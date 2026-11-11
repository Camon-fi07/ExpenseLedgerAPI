CREATE TABLE accounts (
    id uuid PRIMARY KEY,
    email text NOT NULL UNIQUE,
    password_hash text NOT NULL
);

CREATE TABLE sessions (
    token_hash bytea PRIMARY KEY CHECK (octet_length(token_hash) = 32),
    account_id uuid NOT NULL REFERENCES accounts (id) ON DELETE CASCADE,
    expires_at timestamptz NOT NULL
);

CREATE INDEX sessions_expiry_idx ON sessions (expires_at);

CREATE TABLE expenses (
    id uuid PRIMARY KEY,
    owner_id uuid NOT NULL REFERENCES accounts (id) ON DELETE CASCADE,
    amount numeric(12, 2) NOT NULL CHECK (amount > 0 AND amount <> 'NaN'::numeric),
    currency text NOT NULL CHECK (currency IN ('EUR', 'GBP', 'USD')),
    category text NOT NULL CHECK (category IN ('FOOD', 'TRANSPORT', 'HOUSING', 'OTHER')),
    spent_on date NOT NULL CHECK (spent_on BETWEEN DATE '0001-01-01' AND DATE '9999-12-31'),
    description varchar(200) NOT NULL CHECK (btrim(description) <> '')
);

CREATE INDEX expenses_owner_order_idx ON expenses (owner_id, spent_on DESC, id DESC);
