-- V10: the wishlist is called "favorites" everywhere (V9 created it as wishlist_items)
-- NEVER edit this file after it has run. Add V{n}__*.sql instead.

ALTER TABLE wishlist_items RENAME TO favorites;
ALTER SEQUENCE wishlist_items_id_seq RENAME TO favorites_id_seq;
ALTER INDEX wishlist_items_pkey RENAME TO favorites_pkey;
ALTER TABLE favorites RENAME CONSTRAINT uq_wishlist_items_product TO uq_favorites_product;
ALTER TABLE favorites RENAME CONSTRAINT wishlist_items_user_id_fkey TO favorites_user_id_fkey;
ALTER TABLE favorites RENAME CONSTRAINT wishlist_items_product_id_fkey TO favorites_product_id_fkey;
