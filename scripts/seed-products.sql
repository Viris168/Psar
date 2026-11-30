-- Dev-only demo catalog: 4 more categories and 20 more products, each with an opening-stock movement.
-- Not a Flyway migration (tests and prod must not get it). Safe to run more than once.
--   docker exec -i psar-db psql -U psar -d psar < scripts/seed-products.sql

BEGIN;

INSERT INTO categories (name, name_kh, slug, sort_order) VALUES
    ('Snacks',             'នំចំណី',                  'snacks',             3),
    ('Cooking Essentials', 'គ្រឿងទេស និងគ្រឿងផ្សំ',      'cooking-essentials', 4),
    ('Household',          'របស់ប្រើប្រាស់ក្នុងផ្ទះ',        'household',          5),
    ('Personal Care',      'ផលិតផលថែរក្សាខ្លួន',         'personal-care',      6)
ON CONFLICT (slug) DO NOTHING;

WITH seed (sku, name, name_kh, slug, description, category_slug, cost_price, sell_price, quantity, unit) AS (
    VALUES
    -- Rice & Grains
    ('RICE-FRG-25KG',   'Fragrant Rice 25kg',           'អង្ករក្រអូប ២៥គ.ក',        'fragrant-rice-25kg',         'Family-size sack of fragrant Cambodian rice.',        'rice-grains',        26.00, 32.00,  15, 'bag'),
    ('RICE-STK-2KG',    'Sticky Rice 2kg',              'អង្ករដំណើប ២គ.ក',         'sticky-rice-2kg',            'Glutinous rice for num ansom and desserts.',          'rice-grains',         3.80,  5.00,  40, 'bag'),
    ('RICE-NDL-400',    'Dried Rice Noodles 400g',      'គុយទាវស្ងួត ៤០០ក្រាម',      'dried-rice-noodles-400g',    'Flat rice noodles for kuy teav and stir-fries.',      'rice-grains',         0.90,  1.50,  60, 'pack'),
    -- Drinks
    ('DRK-SUGARCANE',   'Sugarcane Juice 330ml',        'ទឹកអំពៅ ៣៣០មល',           'sugarcane-juice-330ml',      'Chilled pressed sugarcane juice with a hint of lime.', 'drinks',             0.55,  1.00,  80, 'bottle'),
    ('DRK-COCONUT-500', 'Coconut Water 500ml',          'ទឹកដូង ៥០០មល',            'coconut-water-500ml',        'Pure young coconut water, no added sugar.',           'drinks',              0.80,  1.50,  50, 'bottle'),
    ('DRK-GREENTEA-500','Green Tea 500ml',              'តែបៃតង ៥០០មល',            'green-tea-500ml',            'Lightly sweetened jasmine green tea.',                'drinks',              0.40,  0.75, 120, 'bottle'),
    -- Snacks
    ('SNK-BANANA-150',  'Banana Chips 150g',            'ចេកចៀនស្ងួត ១៥០ក្រាម',      'banana-chips-150g',          'Crispy fried banana chips, lightly salted.',          'snacks',              0.70,  1.25,  45, 'pack'),
    ('SNK-MANGO-200',   'Dried Mango 200g',             'ស្វាយក្រៀម ២០០ក្រាម',       'dried-mango-200g',           'Soft dried Keo Romeat mango slices.',                 'snacks',              1.60,  2.75,  35, 'pack'),
    ('SNK-PRAWN-100',   'Prawn Crackers 100g',          'នំបង្គា ១០០ក្រាម',          'prawn-crackers-100g',        'Light, crunchy prawn crackers.',                      'snacks',              0.45,  0.80,   6, 'pack'),
    ('SNK-CASHEW-250',  'Roasted Cashews 250g',         'គ្រាប់ស្វាយចន្ទីលីង ២៥០ក្រាម', 'roasted-cashews-250g',       'Kampong Thom cashews, roasted with sea salt.',        'snacks',              3.20,  4.90,  30, 'pack'),
    -- Cooking Essentials
    ('CKG-KPEPPER-100', 'Kampot Black Pepper 100g',     'ម្រេចកំពតខ្មៅ ១០០ក្រាម',     'kampot-black-pepper-100g',   'Whole black peppercorns from Kampot.',                'cooking-essentials',  2.50,  4.00,  40, 'jar'),
    ('CKG-FISHSAUCE',   'Fish Sauce 700ml',             'ទឹកត្រី ៧០០មល',            'fish-sauce-700ml',           'Classic anchovy fish sauce for everyday cooking.',    'cooking-essentials',  0.90,  1.50,  70, 'bottle'),
    ('CKG-PRAHOK-500',  'Prahok 500g',                  'ប្រហុក ៥០០ក្រាម',           'prahok-500g',                'Traditional fermented fish paste from Tonle Sap.',    'cooking-essentials',  1.80,  3.00,  25, 'jar'),
    ('CKG-PALMSUGAR',   'Palm Sugar 500g',              'ស្ករត្នោត ៥០០ក្រាម',        'palm-sugar-500g',            'Kampong Speu palm sugar cakes.',                      'cooking-essentials',  1.20,  2.00,  55, 'pack'),
    ('CKG-SOYSAUCE',    'Soy Sauce 600ml',              'ទឹកស៊ីអ៊ីវ ៦០០មល',          'soy-sauce-600ml',            'Light soy sauce for marinades and dipping.',          'cooking-essentials',  0.85,  1.40,   0, 'bottle'),
    ('CKG-OIL-1L',      'Vegetable Cooking Oil 1L',     'ប្រេងឆា ១លីត្រ',            'vegetable-cooking-oil-1l',   'Refined vegetable oil for frying and stir-fries.',    'cooking-essentials',  1.70,  2.50,  65, 'bottle'),
    -- Household
    ('HH-DISHSOAP-750', 'Dish Soap Lime 750ml',         'ទឹកលាងចាន ៧៥០មល',         'dish-soap-lime-750ml',       'Lime-scented dishwashing liquid.',                    'household',           0.95,  1.60,  50, 'bottle'),
    ('HH-LAUNDRY-1KG',  'Laundry Powder 1kg',           'ម្សៅសាប៊ូ ១គ.ក',            'laundry-powder-1kg',         'Detergent powder for hand and machine wash.',         'household',           1.90,  2.90,  40, 'bag'),
    -- Personal Care
    ('PC-TOOTHPASTE',   'Toothpaste 150g',              'ថ្នាំដុសធ្មេញ ១៥០ក្រាម',      'toothpaste-150g',            'Fluoride toothpaste with fresh mint.',                'personal-care',       0.90,  1.50,  60, 'tube'),
    ('PC-SHAMPOO-400',  'Herbal Shampoo 400ml',         'សាប៊ូកក់សក់ ៤០០មល',        'herbal-shampoo-400ml',       'Gentle shampoo with kaffir lime and aloe.',           'personal-care',       2.10,  3.50,  30, 'bottle')
),
inserted AS (
    INSERT INTO products (sku, name, name_kh, slug, description, category_id, cost_price, sell_price, quantity, unit)
    SELECT s.sku, s.name, s.name_kh, s.slug, s.description, c.id, s.cost_price, s.sell_price, s.quantity, s.unit
    FROM seed s JOIN categories c ON c.slug = s.category_slug
    ON CONFLICT DO NOTHING
    RETURNING id, quantity
)
-- same shape as the existing dev seed's opening-stock rows
INSERT INTO stock_movements (product_id, type, quantity, balance_after, reason, note, created_by)
SELECT id, 'ADJUST', quantity, quantity, 'CORRECTION', 'Opening stock (dev seed)', 1
FROM inserted
WHERE quantity > 0;

COMMIT;
