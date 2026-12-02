CREATE TABLE product_category_link (
    merchant_id uuid NOT NULL,
    store_id uuid NOT NULL,
    menu_id uuid NOT NULL,
    product_id uuid NOT NULL,
    category_id uuid NOT NULL,
    created_at timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY (product_id, category_id),
    FOREIGN KEY (merchant_id, store_id, menu_id, product_id)
        REFERENCES product(merchant_id, store_id, menu_id, id),
    FOREIGN KEY (merchant_id, store_id, menu_id, category_id)
        REFERENCES menu_category(merchant_id, store_id, menu_id, id)
);

CREATE INDEX product_category_link_category_idx ON product_category_link(category_id, product_id);

CREATE VIEW product_category_membership AS
    SELECT merchant_id, store_id, menu_id, id AS product_id, category_id
    FROM product WHERE category_id IS NOT NULL
    UNION
    SELECT merchant_id, store_id, menu_id, product_id, category_id FROM product_category_link;
