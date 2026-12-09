CREATE TABLE products (
    id varchar(64) PRIMARY KEY,
    sku varchar(64) NOT NULL UNIQUE,
    name varchar(200) NOT NULL,
    short_description text NOT NULL,
    description text NOT NULL,
    category varchar(64) NOT NULL,
    price numeric(12,2) NOT NULL CHECK (price >= 0),
    stock_level integer NOT NULL CHECK (stock_level >= 0),
    tags text NOT NULL,
    status varchar(16) NOT NULL CHECK (status IN ('ACTIVE','INACTIVE'))
);

CREATE TABLE purchase_orders (
    order_number varchar(40) PRIMARY KEY,
    customer_email varchar(254) NOT NULL,
    status varchar(16) NOT NULL CHECK (status = 'PLACED'),
    subtotal numeric(26,2) NOT NULL CHECK (subtotal >= 0),
    created_at timestamptz NOT NULL,
    idempotency_key varchar(128) NOT NULL UNIQUE,
    fingerprint char(64) NOT NULL
);
CREATE INDEX orders_customer_history ON purchase_orders (customer_email, created_at DESC, order_number);

CREATE TABLE order_lines (
    order_number varchar(40) NOT NULL REFERENCES purchase_orders(order_number),
    product_id varchar(64) NOT NULL REFERENCES products(id),
    product_name varchar(200) NOT NULL,
    quantity integer NOT NULL CHECK (quantity > 0),
    unit_price numeric(12,2) NOT NULL CHECK (unit_price >= 0),
    PRIMARY KEY (order_number, product_id)
);
