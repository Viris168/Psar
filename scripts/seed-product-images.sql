-- Dev-only: main image for every demo product: the 5 original ones and the 20 from seed-products.sql (run that first).
-- The files are already on Cloudinary (folder psar-dev/products); this only links them. Credits: product-image-credits.md
-- Products that already have an image are skipped, so it is safe to run more than once.
--   docker exec -i psar-db psql -U psar -d psar < scripts/seed-product-images.sql

INSERT INTO product_images (product_id, image_url, storage_key, is_main, sort_order)
SELECT p.id, s.image_url, s.storage_key, TRUE, 0
FROM (VALUES
    ('fragrant-rice-25kg', 'https://res.cloudinary.com/iur6xigi/image/upload/v1796022574/psar-dev/products/6a2d38d0-2a89-45a3-bb79-759fbcdddbc0.jpg', 'psar-dev/products/6a2d38d0-2a89-45a3-bb79-759fbcdddbc0'),
    ('sticky-rice-2kg', 'https://res.cloudinary.com/iur6xigi/image/upload/v1796022576/psar-dev/products/55a6d925-c764-48c6-ae0a-3b6f5f9739f3.jpg', 'psar-dev/products/55a6d925-c764-48c6-ae0a-3b6f5f9739f3'),
    ('dried-rice-noodles-400g', 'https://res.cloudinary.com/iur6xigi/image/upload/v1796022578/psar-dev/products/a34648bd-1b5c-4a65-8b9b-6da03cda958b.jpg', 'psar-dev/products/a34648bd-1b5c-4a65-8b9b-6da03cda958b'),
    ('sugarcane-juice-330ml', 'https://res.cloudinary.com/iur6xigi/image/upload/v1796022580/psar-dev/products/a8629709-4ef0-49a2-9911-c09fb724fd10.jpg', 'psar-dev/products/a8629709-4ef0-49a2-9911-c09fb724fd10'),
    ('coconut-water-500ml', 'https://res.cloudinary.com/iur6xigi/image/upload/v1796022583/psar-dev/products/fb97932a-8f8a-4cae-b2c5-c54e8123d282.jpg', 'psar-dev/products/fb97932a-8f8a-4cae-b2c5-c54e8123d282'),
    ('green-tea-500ml', 'https://res.cloudinary.com/iur6xigi/image/upload/v1796022585/psar-dev/products/67488ddd-155d-41f6-a6e9-63cf28457012.jpg', 'psar-dev/products/67488ddd-155d-41f6-a6e9-63cf28457012'),
    ('banana-chips-150g', 'https://res.cloudinary.com/iur6xigi/image/upload/v1796022587/psar-dev/products/e8a0b649-9ef8-4c18-935e-47c56613ee61.jpg', 'psar-dev/products/e8a0b649-9ef8-4c18-935e-47c56613ee61'),
    ('dried-mango-200g', 'https://res.cloudinary.com/iur6xigi/image/upload/v1796022588/psar-dev/products/4d5bed61-8c2c-4289-ba6b-c5962b4bf468.jpg', 'psar-dev/products/4d5bed61-8c2c-4289-ba6b-c5962b4bf468'),
    ('prawn-crackers-100g', 'https://res.cloudinary.com/iur6xigi/image/upload/v1796022590/psar-dev/products/47ae5299-ee03-4bf8-b085-80e2a4178931.jpg', 'psar-dev/products/47ae5299-ee03-4bf8-b085-80e2a4178931'),
    ('roasted-cashews-250g', 'https://res.cloudinary.com/iur6xigi/image/upload/v1796022592/psar-dev/products/dfc48799-f6c0-4f37-8753-56b4c95337ff.jpg', 'psar-dev/products/dfc48799-f6c0-4f37-8753-56b4c95337ff'),
    ('kampot-black-pepper-100g', 'https://res.cloudinary.com/iur6xigi/image/upload/v1796022594/psar-dev/products/764eb024-b23c-448b-b04e-109f94a2123b.jpg', 'psar-dev/products/764eb024-b23c-448b-b04e-109f94a2123b'),
    ('fish-sauce-700ml', 'https://res.cloudinary.com/iur6xigi/image/upload/v1796022596/psar-dev/products/51e3f254-6103-4ae8-96d3-d53ee6d13acb.jpg', 'psar-dev/products/51e3f254-6103-4ae8-96d3-d53ee6d13acb'),
    ('prahok-500g', 'https://res.cloudinary.com/iur6xigi/image/upload/v1796022598/psar-dev/products/cdecabee-35a0-414a-82ca-9a6d1d9046d3.jpg', 'psar-dev/products/cdecabee-35a0-414a-82ca-9a6d1d9046d3'),
    ('palm-sugar-500g', 'https://res.cloudinary.com/iur6xigi/image/upload/v1796022600/psar-dev/products/254e7e00-b415-4cf0-a45c-07c45e65bca1.jpg', 'psar-dev/products/254e7e00-b415-4cf0-a45c-07c45e65bca1'),
    ('soy-sauce-600ml', 'https://res.cloudinary.com/iur6xigi/image/upload/v1796022602/psar-dev/products/25bc24ac-4efd-46c7-9c7a-a215c753ed77.webp', 'psar-dev/products/25bc24ac-4efd-46c7-9c7a-a215c753ed77'),
    ('vegetable-cooking-oil-1l', 'https://res.cloudinary.com/iur6xigi/image/upload/v1796022604/psar-dev/products/a6d1cac9-17d6-4a4e-9ae8-11ff600f34af.jpg', 'psar-dev/products/a6d1cac9-17d6-4a4e-9ae8-11ff600f34af'),
    ('dish-soap-lime-750ml', 'https://res.cloudinary.com/iur6xigi/image/upload/v1796022606/psar-dev/products/0be9487c-b8dd-4127-bdaa-d48b37b4a7cd.jpg', 'psar-dev/products/0be9487c-b8dd-4127-bdaa-d48b37b4a7cd'),
    ('laundry-powder-1kg', 'https://res.cloudinary.com/iur6xigi/image/upload/v1796022608/psar-dev/products/3b19d381-fa24-47a5-be2f-d3791b88f62f.webp', 'psar-dev/products/3b19d381-fa24-47a5-be2f-d3791b88f62f'),
    ('toothpaste-150g', 'https://res.cloudinary.com/iur6xigi/image/upload/v1796022610/psar-dev/products/42898253-fb9a-47fc-8343-64d67d8464b7.jpg', 'psar-dev/products/42898253-fb9a-47fc-8343-64d67d8464b7'),
    ('herbal-shampoo-400ml', 'https://res.cloudinary.com/iur6xigi/image/upload/v1796022612/psar-dev/products/82c24ae8-6cd1-4215-a01b-3dfed12560e8.jpg', 'psar-dev/products/82c24ae8-6cd1-4215-a01b-3dfed12560e8'),
    ('red-rice-2kg', 'https://res.cloudinary.com/iur6xigi/image/upload/v1796023445/psar-dev/products/7e584f1c-5e89-42c4-9bcf-c817b0fed5e1.jpg', 'psar-dev/products/7e584f1c-5e89-42c4-9bcf-c817b0fed5e1'),
    ('mineral-water-1-5l', 'https://res.cloudinary.com/iur6xigi/image/upload/v1796023448/psar-dev/products/97247ae8-1cd5-4c71-9aca-75527d42ba0b.jpg', 'psar-dev/products/97247ae8-1cd5-4c71-9aca-75527d42ba0b'),
    ('iced-coffee-can-250ml', 'https://res.cloudinary.com/iur6xigi/image/upload/v1796023449/psar-dev/products/25de1452-4d3e-406b-a942-c6cf8a88cb35.jpg', 'psar-dev/products/25de1452-4d3e-406b-a942-c6cf8a88cb35'),
    ('jasmine-rice-5kg', 'https://res.cloudinary.com/iur6xigi/image/upload/v1796023498/psar-dev/products/051ecee4-468b-4124-b19b-ac5ee806abb7.jpg', 'psar-dev/products/051ecee4-468b-4124-b19b-ac5ee806abb7'),
    ('palm-sugar-juice-330ml', 'https://res.cloudinary.com/iur6xigi/image/upload/v1796023500/psar-dev/products/183feaf7-f6b4-483b-8d7d-7bc289b39ccd.jpg', 'psar-dev/products/183feaf7-f6b4-483b-8d7d-7bc289b39ccd')
) AS s (slug, image_url, storage_key)
JOIN products p ON p.slug = s.slug
WHERE NOT EXISTS (SELECT 1 FROM product_images i WHERE i.product_id = p.id);
