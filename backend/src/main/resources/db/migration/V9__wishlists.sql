-- V9: customers' wishlists (saved products)
-- NEVER edit this file after it has run. Add V{n}__*.sql instead.

-- One row per saved product. Deleting the user or the product removes the row; an inactive product stays saved
-- but is left out of the list until it is active again.
CREATE TABLE wishlist_items (
    id          BIGSERIAL    PRIMARY KEY,
    user_id     BIGINT       NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    product_id  BIGINT       NOT NULL REFERENCES products (id) ON DELETE CASCADE,
    created_at  TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    CONSTRAINT uq_wishlist_items_product UNIQUE (user_id, product_id)
);
