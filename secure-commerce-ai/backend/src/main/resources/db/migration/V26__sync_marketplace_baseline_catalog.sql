-- ===========================================================================
-- V26__sync_marketplace_baseline_catalog.sql
-- SHOPIVO — Production Catalog Synchronization (Local Baseline -> Render)
--
-- Changes applied:
--   1. Upserts 6 verified seller accounts (5 demo brand sellers + user store)
--   2. Harmonizes & upserts all 13 marketplace categories (updating 3 slugs in place)
--   3. Idempotently inserts/updates all 101 catalog products (including Pipe Cleaner kit)
--
-- Safety Guarantees:
--   - NO DELETE or TRUNCATE statements (preserves existing 32 products & orders)
--   - Relies on unique natural keys: users(email), categories(slug), products(slug)
--   - Uses database sequences for IDs (no local primary key hardcoding)
--   - Zero slug overlap with existing Render baseline
-- ===========================================================================

-- ---------------------------------------------------------------------------
-- STEP 1: Ensure Verified Seller Accounts Exist
-- ---------------------------------------------------------------------------
INSERT INTO users (email, password_hash, first_name, last_name, role, enabled, auth_provider, login_count, created_at, updated_at)
VALUES ('r210724@rguktrkv.ac.in', '$2a$12$MZnuqjYJxnKDnmx1Os.dN.bqybMlfOTIesCGgyTJb15tyuFmh2QwS', 'R210724', 'CHOWDAVARAM SREEJA', 'SELLER', TRUE, 'GOOGLE', 0, NOW(), NOW())
ON CONFLICT (email) DO UPDATE SET
    role = EXCLUDED.role,
    enabled = TRUE,
    updated_at = NOW();

INSERT INTO users (email, password_hash, first_name, last_name, role, enabled, auth_provider, login_count, created_at, updated_at)
VALUES ('seller@beautybloom.shopivo.demo', '$2a$12$nRRL01nkfdpuro.YHYp9H.LyCjYtjsNi.Wfho/cZ.PmMmhzk1HHOi', 'BeautyBloom', 'Store', 'SELLER', TRUE, 'LOCAL', 0, NOW(), NOW())
ON CONFLICT (email) DO UPDATE SET
    role = EXCLUDED.role,
    enabled = TRUE,
    updated_at = NOW();

INSERT INTO users (email, password_hash, first_name, last_name, role, enabled, auth_provider, login_count, created_at, updated_at)
VALUES ('seller@fitzone.shopivo.demo', '$2a$12$nRRL01nkfdpuro.YHYp9H.LyCjYtjsNi.Wfho/cZ.PmMmhzk1HHOi', 'FitZone', 'Sports', 'SELLER', TRUE, 'LOCAL', 0, NOW(), NOW())
ON CONFLICT (email) DO UPDATE SET
    role = EXCLUDED.role,
    enabled = TRUE,
    updated_at = NOW();

INSERT INTO users (email, password_hash, first_name, last_name, role, enabled, auth_provider, login_count, created_at, updated_at)
VALUES ('seller@homenest.shopivo.demo', '$2a$12$nRRL01nkfdpuro.YHYp9H.LyCjYtjsNi.Wfho/cZ.PmMmhzk1HHOi', 'HomeNest', 'Living', 'SELLER', TRUE, 'LOCAL', 0, NOW(), NOW())
ON CONFLICT (email) DO UPDATE SET
    role = EXCLUDED.role,
    enabled = TRUE,
    updated_at = NOW();

INSERT INTO users (email, password_hash, first_name, last_name, role, enabled, auth_provider, login_count, created_at, updated_at)
VALUES ('seller@technova.shopivo.demo', '$2a$12$nRRL01nkfdpuro.YHYp9H.LyCjYtjsNi.Wfho/cZ.PmMmhzk1HHOi', 'TechNova', 'Electronics', 'SELLER', TRUE, 'LOCAL', 0, NOW(), NOW())
ON CONFLICT (email) DO UPDATE SET
    role = EXCLUDED.role,
    enabled = TRUE,
    updated_at = NOW();

INSERT INTO users (email, password_hash, first_name, last_name, role, enabled, auth_provider, login_count, created_at, updated_at)
VALUES ('seller@urbanstyle.shopivo.demo', '$2a$12$nRRL01nkfdpuro.YHYp9H.LyCjYtjsNi.Wfho/cZ.PmMmhzk1HHOi', 'UrbanStyle', 'Fashion', 'SELLER', TRUE, 'LOCAL', 0, NOW(), NOW())
ON CONFLICT (email) DO UPDATE SET
    role = EXCLUDED.role,
    enabled = TRUE,
    updated_at = NOW();


-- ---------------------------------------------------------------------------
-- STEP 2: Harmonize Categories (Update in-place for existing, insert new)
-- ---------------------------------------------------------------------------
-- In-place update for original V3 categories with modernized names & slugs
UPDATE categories SET name = 'Books & Stationery', slug = 'books-stationery', 
    description = 'Best-selling novels, academic reference books, premium notebooks, luxury pens, and desk organisers.'
WHERE slug = 'books' AND NOT EXISTS (SELECT 1 FROM categories WHERE slug = 'books-stationery');

UPDATE categories SET name = 'Sports & Fitness', slug = 'sports-fitness',
    description = 'Durable sports gear, gym accessories, training weights, yoga mats, and active lifestyle equipment.'
WHERE slug = 'sports-outdoors' AND NOT EXISTS (SELECT 1 FROM categories WHERE slug = 'sports-fitness');

UPDATE categories SET name = 'Beauty & Personal Care', slug = 'beauty-personal-care',
    description = 'Dermatologist-tested skincare serums, organic haircare, herbal face ubtans, and premium cosmetic formulations.'
WHERE slug = 'beauty-care' AND NOT EXISTS (SELECT 1 FROM categories WHERE slug = 'beauty-personal-care');

-- Ensure all 13 categories exist idempotently
INSERT INTO categories (name, slug, description, is_active, created_at) VALUES
    ('Electronics', 'electronics', 'High-performance consumer electronics, premium audio gear, smart displays, and modern computing devices.', TRUE, NOW()),
    ('Clothing', 'clothing', 'Contemporary men''s and women''s apparel, breathable casuals, formalwear, and premium seasonal collections.', TRUE, NOW()),
    ('Books & Stationery', 'books-stationery', 'Best-selling novels, academic reference books, premium notebooks, luxury pens, and desk organisers.', TRUE, NOW()),
    ('Home & Kitchen', 'home-kitchen', 'Durable cookware, modern kitchen appliances, airtight storage sets, and functional home utility essentials.', TRUE, NOW()),
    ('Sports & Fitness', 'sports-fitness', 'Durable sports gear, gym accessories, training weights, yoga mats, and active lifestyle equipment.', TRUE, NOW()),
    ('Beauty & Personal Care', 'beauty-personal-care', 'Dermatologist-tested skincare serums, organic haircare, herbal face ubtans, and premium cosmetic formulations.', TRUE, NOW()),
    ('Footwear', 'footwear', 'Ergonomic running sneakers, formal leather shoes, lightweight canvas loafers, and cushioned comfort sliders.', TRUE, NOW()),
    ('Watches', 'watches', 'Minimalist analog wristwatches, rugged digital chronographs, luxury mesh timepieces, and everyday sports watches.', TRUE, NOW()),
    ('Bags & Accessories', 'bags-accessories', 'Waterproof commuter backpacks, genuine leather bifold wallets, travel duffels, and everyday cardholders.', TRUE, NOW()),
    ('Mobile Accessories', 'mobile-accessories', 'Braided fast-charging cables, MagSafe-compatible phone cases, 9H tempered glass, and car mounts.', TRUE, NOW()),
    ('Home Decor', 'home-decor', 'Aesthetic ceramic vases, soothing soy scented candles, warm ambient fairy lights, and minimalist wall canvas art.', TRUE, NOW()),
    ('Toys & Games', 'toys-games', 'Wooden brain-teaser puzzles, classic family board games, magnetic building tiles, and plush comfort toys.', TRUE, NOW()),
    ('Grocery & Daily Essentials', 'grocery-daily-essentials', 'Cold-pressed organic oils, premium roasted nuts, aromatic whole spices, and artisan herbal green teas.', TRUE, NOW())
ON CONFLICT (slug) DO UPDATE SET
    name = EXCLUDED.name,
    description = EXCLUDED.description,
    is_active = TRUE;


-- ---------------------------------------------------------------------------
-- STEP 3: Idempotently Upsert the 101 Baseline Products
-- ---------------------------------------------------------------------------
-- Product 1/101: Sony WH-1000XM5 Wireless Noise Cancelling Headphones
INSERT INTO products (
    seller_id,
    category_id,
    name,
    slug,
    description,
    price,
    stock_quantity,
    image_url,
    status,
    created_at,
    updated_at
) VALUES (
    (SELECT id FROM users WHERE email = 'seller@technova.shopivo.demo'),
    (SELECT id FROM categories WHERE slug = 'electronics'),
    'Sony WH-1000XM5 Wireless Noise Cancelling Headphones',
    'sony-wh-1000xm5-wireless-noise-cancelling-headphones',
    'Industry-leading noise cancellation powered by dual processors and 8 microphones. Features Auto NC Optimizer, 30-hour battery life, and crystal-clear hands-free calling with beamforming microphones.',
    89.00,
    45,
    '/uploads/products/electronics-sony-wh1000xm5.jpg',
    'APPROVED',
    NOW(),
    NOW()
)
ON CONFLICT (slug) DO UPDATE SET
    name = EXCLUDED.name,
    description = EXCLUDED.description,
    price = EXCLUDED.price,
    stock_quantity = EXCLUDED.stock_quantity,
    image_url = EXCLUDED.image_url,
    status = EXCLUDED.status,
    category_id = EXCLUDED.category_id,
    updated_at = NOW()
WHERE products.seller_id = EXCLUDED.seller_id OR products.seller_id IN (
    SELECT id FROM users WHERE email IN (
        'seller@technova.shopivo.demo',
        'seller@urbanstyle.shopivo.demo',
        'seller@homenest.shopivo.demo',
        'seller@beautybloom.shopivo.demo',
        'seller@fitzone.shopivo.demo',
        'r210724@rguktrkv.ac.in',
        'seller@securecommerce.dev'
    )
);

-- Product 2/101: Apple AirPods Pro 2nd Generation with MagSafe Case
INSERT INTO products (
    seller_id,
    category_id,
    name,
    slug,
    description,
    price,
    stock_quantity,
    image_url,
    status,
    created_at,
    updated_at
) VALUES (
    (SELECT id FROM users WHERE email = 'seller@technova.shopivo.demo'),
    (SELECT id FROM categories WHERE slug = 'electronics'),
    'Apple AirPods Pro 2nd Generation with MagSafe Case',
    'apple-airpods-pro-2nd-generation-magsafe',
    'Active Noise Cancellation with Adaptive Audio and Transparency mode. Powered by the Apple H2 headphone chip, offering personalized spatial audio with dynamic head tracking and up to 30 hours of total listening time.',
    79.00,
    60,
    '/uploads/products/electronics-apple-airpods-pro.jpg',
    'APPROVED',
    NOW(),
    NOW()
)
ON CONFLICT (slug) DO UPDATE SET
    name = EXCLUDED.name,
    description = EXCLUDED.description,
    price = EXCLUDED.price,
    stock_quantity = EXCLUDED.stock_quantity,
    image_url = EXCLUDED.image_url,
    status = EXCLUDED.status,
    category_id = EXCLUDED.category_id,
    updated_at = NOW()
WHERE products.seller_id = EXCLUDED.seller_id OR products.seller_id IN (
    SELECT id FROM users WHERE email IN (
        'seller@technova.shopivo.demo',
        'seller@urbanstyle.shopivo.demo',
        'seller@homenest.shopivo.demo',
        'seller@beautybloom.shopivo.demo',
        'seller@fitzone.shopivo.demo',
        'r210724@rguktrkv.ac.in',
        'seller@securecommerce.dev'
    )
);

-- Product 3/101: Samsung 55-Inch QLED 4K Smart TV Q70C
INSERT INTO products (
    seller_id,
    category_id,
    name,
    slug,
    description,
    price,
    stock_quantity,
    image_url,
    status,
    created_at,
    updated_at
) VALUES (
    (SELECT id FROM users WHERE email = 'seller@technova.shopivo.demo'),
    (SELECT id FROM categories WHERE slug = 'electronics'),
    'Samsung 55-Inch QLED 4K Smart TV Q70C',
    'samsung-55-inch-qled-4k-smart-tv',
    'Quantum Processor 4K with AI upscaling, 100% Color Volume with Quantum Dot technology, Motion Xcelerator Turbo+ for 120Hz smooth gaming, and built-in Smart Hub streaming platform.',
    99.00,
    20,
    '/uploads/products/electronics-samsung-qled-tv.jpg',
    'APPROVED',
    NOW(),
    NOW()
)
ON CONFLICT (slug) DO UPDATE SET
    name = EXCLUDED.name,
    description = EXCLUDED.description,
    price = EXCLUDED.price,
    stock_quantity = EXCLUDED.stock_quantity,
    image_url = EXCLUDED.image_url,
    status = EXCLUDED.status,
    category_id = EXCLUDED.category_id,
    updated_at = NOW()
WHERE products.seller_id = EXCLUDED.seller_id OR products.seller_id IN (
    SELECT id FROM users WHERE email IN (
        'seller@technova.shopivo.demo',
        'seller@urbanstyle.shopivo.demo',
        'seller@homenest.shopivo.demo',
        'seller@beautybloom.shopivo.demo',
        'seller@fitzone.shopivo.demo',
        'r210724@rguktrkv.ac.in',
        'seller@securecommerce.dev'
    )
);

-- Product 4/101: MacBook Air M2 Chip 13-Inch 8GB RAM 256GB SSD
INSERT INTO products (
    seller_id,
    category_id,
    name,
    slug,
    description,
    price,
    stock_quantity,
    image_url,
    status,
    created_at,
    updated_at
) VALUES (
    (SELECT id FROM users WHERE email = 'seller@technova.shopivo.demo'),
    (SELECT id FROM categories WHERE slug = 'electronics'),
    'MacBook Air M2 Chip 13-Inch 8GB RAM 256GB SSD',
    'macbook-air-m2-chip-13-inch',
    'Strikingly thin design with a 13.6-inch Liquid Retina display, 500 nits brightness, Apple M2 chip with 8-core CPU and 10-core GPU, up to 18 hours of battery life, and MagSafe fast charging.',
    99.00,
    18,
    '/uploads/products/electronics-macbook-air-m2.jpg',
    'APPROVED',
    NOW(),
    NOW()
)
ON CONFLICT (slug) DO UPDATE SET
    name = EXCLUDED.name,
    description = EXCLUDED.description,
    price = EXCLUDED.price,
    stock_quantity = EXCLUDED.stock_quantity,
    image_url = EXCLUDED.image_url,
    status = EXCLUDED.status,
    category_id = EXCLUDED.category_id,
    updated_at = NOW()
WHERE products.seller_id = EXCLUDED.seller_id OR products.seller_id IN (
    SELECT id FROM users WHERE email IN (
        'seller@technova.shopivo.demo',
        'seller@urbanstyle.shopivo.demo',
        'seller@homenest.shopivo.demo',
        'seller@beautybloom.shopivo.demo',
        'seller@fitzone.shopivo.demo',
        'r210724@rguktrkv.ac.in',
        'seller@securecommerce.dev'
    )
);

-- Product 5/101: Realme Narzo 70 Pro 5G Smartphone 8GB+128GB
INSERT INTO products (
    seller_id,
    category_id,
    name,
    slug,
    description,
    price,
    stock_quantity,
    image_url,
    status,
    created_at,
    updated_at
) VALUES (
    (SELECT id FROM users WHERE email = 'seller@technova.shopivo.demo'),
    (SELECT id FROM categories WHERE slug = 'electronics'),
    'Realme Narzo 70 Pro 5G Smartphone 8GB+128GB',
    'realme-narzo-70-pro-5g-smartphone',
    'Sony IMX890 OIS flagship camera sensor, 120Hz AMOLED display, Dimensity 7050 5G chipset, 67W SUPERVOOC fast charging, and air gesture navigation controls.',
    89.00,
    40,
    '/uploads/products/electronics-realme-narzo-5g.jpg',
    'APPROVED',
    NOW(),
    NOW()
)
ON CONFLICT (slug) DO UPDATE SET
    name = EXCLUDED.name,
    description = EXCLUDED.description,
    price = EXCLUDED.price,
    stock_quantity = EXCLUDED.stock_quantity,
    image_url = EXCLUDED.image_url,
    status = EXCLUDED.status,
    category_id = EXCLUDED.category_id,
    updated_at = NOW()
WHERE products.seller_id = EXCLUDED.seller_id OR products.seller_id IN (
    SELECT id FROM users WHERE email IN (
        'seller@technova.shopivo.demo',
        'seller@urbanstyle.shopivo.demo',
        'seller@homenest.shopivo.demo',
        'seller@beautybloom.shopivo.demo',
        'seller@fitzone.shopivo.demo',
        'r210724@rguktrkv.ac.in',
        'seller@securecommerce.dev'
    )
);

-- Product 6/101: Logitech MX Master 3S Wireless Mouse
INSERT INTO products (
    seller_id,
    category_id,
    name,
    slug,
    description,
    price,
    stock_quantity,
    image_url,
    status,
    created_at,
    updated_at
) VALUES (
    (SELECT id FROM users WHERE email = 'seller@technova.shopivo.demo'),
    (SELECT id FROM categories WHERE slug = 'electronics'),
    'Logitech MX Master 3S Wireless Mouse',
    'logitech-mx-master-3s-wireless-mouse',
    'Quiet Clicks ergonomic mouse with 8000 DPI tracking on any glass surface, MagSpeed electromagnetic scrolling at 1000 lines per second, and multi-device Flow cross-computer control.',
    59.00,
    75,
    '/uploads/products/electronics-logitech-mx-master-3s.jpg',
    'APPROVED',
    NOW(),
    NOW()
)
ON CONFLICT (slug) DO UPDATE SET
    name = EXCLUDED.name,
    description = EXCLUDED.description,
    price = EXCLUDED.price,
    stock_quantity = EXCLUDED.stock_quantity,
    image_url = EXCLUDED.image_url,
    status = EXCLUDED.status,
    category_id = EXCLUDED.category_id,
    updated_at = NOW()
WHERE products.seller_id = EXCLUDED.seller_id OR products.seller_id IN (
    SELECT id FROM users WHERE email IN (
        'seller@technova.shopivo.demo',
        'seller@urbanstyle.shopivo.demo',
        'seller@homenest.shopivo.demo',
        'seller@beautybloom.shopivo.demo',
        'seller@fitzone.shopivo.demo',
        'r210724@rguktrkv.ac.in',
        'seller@securecommerce.dev'
    )
);

-- Product 7/101: GoPro HERO12 Black Action Camera 5.3K
INSERT INTO products (
    seller_id,
    category_id,
    name,
    slug,
    description,
    price,
    stock_quantity,
    image_url,
    status,
    created_at,
    updated_at
) VALUES (
    (SELECT id FROM users WHERE email = 'seller@technova.shopivo.demo'),
    (SELECT id FROM categories WHERE slug = 'electronics'),
    'GoPro HERO12 Black Action Camera 5.3K',
    'gopro-hero12-black-action-camera',
    'Incredible 5.3K60 video resolution, HyperSmooth 6.0 award-winning stabilization, rugged waterproof build up to 33ft, HDR video capabilities, and Bluetooth audio support for external mics.',
    95.00,
    25,
    '/uploads/products/electronics-gopro-hero12-black.jpg',
    'APPROVED',
    NOW(),
    NOW()
)
ON CONFLICT (slug) DO UPDATE SET
    name = EXCLUDED.name,
    description = EXCLUDED.description,
    price = EXCLUDED.price,
    stock_quantity = EXCLUDED.stock_quantity,
    image_url = EXCLUDED.image_url,
    status = EXCLUDED.status,
    category_id = EXCLUDED.category_id,
    updated_at = NOW()
WHERE products.seller_id = EXCLUDED.seller_id OR products.seller_id IN (
    SELECT id FROM users WHERE email IN (
        'seller@technova.shopivo.demo',
        'seller@urbanstyle.shopivo.demo',
        'seller@homenest.shopivo.demo',
        'seller@beautybloom.shopivo.demo',
        'seller@fitzone.shopivo.demo',
        'r210724@rguktrkv.ac.in',
        'seller@securecommerce.dev'
    )
);

-- Product 8/101: Anker 727 Charging Station 100W GaN Desktop Charger
INSERT INTO products (
    seller_id,
    category_id,
    name,
    slug,
    description,
    price,
    stock_quantity,
    image_url,
    status,
    created_at,
    updated_at
) VALUES (
    (SELECT id FROM users WHERE email = 'seller@technova.shopivo.demo'),
    (SELECT id FROM categories WHERE slug = 'electronics'),
    'Anker 727 Charging Station 100W GaN Desktop Charger',
    'anker-727-charging-station-100w-gan',
    'Ultra-compact 6-in-1 power strip with 2 USB-C ports, 2 USB-A ports, and 2 AC outlets. GaNPrime technology delivers up to 100W high-speed charging to laptops, phones, and tablets simultaneously.',
    49.00,
    80,
    '/uploads/products/electronics-anker-100w-gan-charger.jpg',
    'APPROVED',
    NOW(),
    NOW()
)
ON CONFLICT (slug) DO UPDATE SET
    name = EXCLUDED.name,
    description = EXCLUDED.description,
    price = EXCLUDED.price,
    stock_quantity = EXCLUDED.stock_quantity,
    image_url = EXCLUDED.image_url,
    status = EXCLUDED.status,
    category_id = EXCLUDED.category_id,
    updated_at = NOW()
WHERE products.seller_id = EXCLUDED.seller_id OR products.seller_id IN (
    SELECT id FROM users WHERE email IN (
        'seller@technova.shopivo.demo',
        'seller@urbanstyle.shopivo.demo',
        'seller@homenest.shopivo.demo',
        'seller@beautybloom.shopivo.demo',
        'seller@fitzone.shopivo.demo',
        'r210724@rguktrkv.ac.in',
        'seller@securecommerce.dev'
    )
);

-- Product 9/101: Men's Premium Oxford Cotton Shirt — Slim Fit
INSERT INTO products (
    seller_id,
    category_id,
    name,
    slug,
    description,
    price,
    stock_quantity,
    image_url,
    status,
    created_at,
    updated_at
) VALUES (
    (SELECT id FROM users WHERE email = 'seller@urbanstyle.shopivo.demo'),
    (SELECT id FROM categories WHERE slug = 'clothing'),
    'Men''s Premium Oxford Cotton Shirt — Slim Fit',
    'mens-premium-oxford-cotton-shirt',
    '100% long-staple combed cotton woven in a timeless Oxford basketweave. Button-down collar, tailored slim fit silhouette, wrinkle-resistant finish, and mother-of-pearl style buttons.',
    49.00,
    50,
    '/uploads/products/clothing-mens-oxford-shirt.jpg',
    'APPROVED',
    NOW(),
    NOW()
)
ON CONFLICT (slug) DO UPDATE SET
    name = EXCLUDED.name,
    description = EXCLUDED.description,
    price = EXCLUDED.price,
    stock_quantity = EXCLUDED.stock_quantity,
    image_url = EXCLUDED.image_url,
    status = EXCLUDED.status,
    category_id = EXCLUDED.category_id,
    updated_at = NOW()
WHERE products.seller_id = EXCLUDED.seller_id OR products.seller_id IN (
    SELECT id FROM users WHERE email IN (
        'seller@technova.shopivo.demo',
        'seller@urbanstyle.shopivo.demo',
        'seller@homenest.shopivo.demo',
        'seller@beautybloom.shopivo.demo',
        'seller@fitzone.shopivo.demo',
        'r210724@rguktrkv.ac.in',
        'seller@securecommerce.dev'
    )
);

-- Product 10/101: Women's Rayon Printed Palazzo Set with Dupatta
INSERT INTO products (
    seller_id,
    category_id,
    name,
    slug,
    description,
    price,
    stock_quantity,
    image_url,
    status,
    created_at,
    updated_at
) VALUES (
    (SELECT id FROM users WHERE email = 'seller@urbanstyle.shopivo.demo'),
    (SELECT id FROM categories WHERE slug = 'clothing'),
    'Women''s Rayon Printed Palazzo Set with Dupatta',
    'womens-rayon-printed-palazzo-set',
    'Elegant ethnic floral printed straight kurta paired with wide-leg breathable rayon palazzo pants and a matching lightweight chiffon dupatta. Ideal for festive and casual daily wear.',
    59.00,
    65,
    '/uploads/products/clothing-womens-palazzo-set.jpg',
    'APPROVED',
    NOW(),
    NOW()
)
ON CONFLICT (slug) DO UPDATE SET
    name = EXCLUDED.name,
    description = EXCLUDED.description,
    price = EXCLUDED.price,
    stock_quantity = EXCLUDED.stock_quantity,
    image_url = EXCLUDED.image_url,
    status = EXCLUDED.status,
    category_id = EXCLUDED.category_id,
    updated_at = NOW()
WHERE products.seller_id = EXCLUDED.seller_id OR products.seller_id IN (
    SELECT id FROM users WHERE email IN (
        'seller@technova.shopivo.demo',
        'seller@urbanstyle.shopivo.demo',
        'seller@homenest.shopivo.demo',
        'seller@beautybloom.shopivo.demo',
        'seller@fitzone.shopivo.demo',
        'r210724@rguktrkv.ac.in',
        'seller@securecommerce.dev'
    )
);

-- Product 11/101: Men's Slim Fit Denim Jeans — Stretch Comfort Waist
INSERT INTO products (
    seller_id,
    category_id,
    name,
    slug,
    description,
    price,
    stock_quantity,
    image_url,
    status,
    created_at,
    updated_at
) VALUES (
    (SELECT id FROM users WHERE email = 'seller@urbanstyle.shopivo.demo'),
    (SELECT id FROM categories WHERE slug = 'clothing'),
    'Men''s Slim Fit Denim Jeans — Stretch Comfort Waist',
    'mens-slim-fit-denim-jeans',
    'Classic 5-pocket blue wash denim crafted from 98% cotton and 2% elastane for unrestricted all-day flexibility. Reinforced bar-tack stitching and antique brass metal zipper fly.',
    69.00,
    55,
    '/uploads/products/clothing-mens-denim-jeans.jpg',
    'APPROVED',
    NOW(),
    NOW()
)
ON CONFLICT (slug) DO UPDATE SET
    name = EXCLUDED.name,
    description = EXCLUDED.description,
    price = EXCLUDED.price,
    stock_quantity = EXCLUDED.stock_quantity,
    image_url = EXCLUDED.image_url,
    status = EXCLUDED.status,
    category_id = EXCLUDED.category_id,
    updated_at = NOW()
WHERE products.seller_id = EXCLUDED.seller_id OR products.seller_id IN (
    SELECT id FROM users WHERE email IN (
        'seller@technova.shopivo.demo',
        'seller@urbanstyle.shopivo.demo',
        'seller@homenest.shopivo.demo',
        'seller@beautybloom.shopivo.demo',
        'seller@fitzone.shopivo.demo',
        'r210724@rguktrkv.ac.in',
        'seller@securecommerce.dev'
    )
);

-- Product 12/101: Women's Cotton A-Line Midi Dress with Pockets
INSERT INTO products (
    seller_id,
    category_id,
    name,
    slug,
    description,
    price,
    stock_quantity,
    image_url,
    status,
    created_at,
    updated_at
) VALUES (
    (SELECT id FROM users WHERE email = 'seller@urbanstyle.shopivo.demo'),
    (SELECT id FROM categories WHERE slug = 'clothing'),
    'Women''s Cotton A-Line Midi Dress with Pockets',
    'womens-cotton-a-line-midi-dress',
    'Breathable pure organic cotton midi dress featuring a flattering square neckline, smocked bodice, discreet side seam pockets, and a flared tier skirt suitable for warm sunny outings.',
    55.00,
    40,
    '/uploads/products/clothing-womens-cotton-midi-dress.jpg',
    'APPROVED',
    NOW(),
    NOW()
)
ON CONFLICT (slug) DO UPDATE SET
    name = EXCLUDED.name,
    description = EXCLUDED.description,
    price = EXCLUDED.price,
    stock_quantity = EXCLUDED.stock_quantity,
    image_url = EXCLUDED.image_url,
    status = EXCLUDED.status,
    category_id = EXCLUDED.category_id,
    updated_at = NOW()
WHERE products.seller_id = EXCLUDED.seller_id OR products.seller_id IN (
    SELECT id FROM users WHERE email IN (
        'seller@technova.shopivo.demo',
        'seller@urbanstyle.shopivo.demo',
        'seller@homenest.shopivo.demo',
        'seller@beautybloom.shopivo.demo',
        'seller@fitzone.shopivo.demo',
        'r210724@rguktrkv.ac.in',
        'seller@securecommerce.dev'
    )
);

-- Product 13/101: Men's Linen Casual Shirt — Half Sleeve Summer
INSERT INTO products (
    seller_id,
    category_id,
    name,
    slug,
    description,
    price,
    stock_quantity,
    image_url,
    status,
    created_at,
    updated_at
) VALUES (
    (SELECT id FROM users WHERE email = 'seller@urbanstyle.shopivo.demo'),
    (SELECT id FROM categories WHERE slug = 'clothing'),
    'Men''s Linen Casual Shirt — Half Sleeve Summer',
    'mens-linen-casual-shirt-half-sleeve',
    'Lightweight pure linen casual half-sleeve shirt with Cuban camp collar. Naturally cooling, sweat-wicking texture, and relaxed comfort cut designed for breezy summer weekends.',
    45.00,
    60,
    '/uploads/products/clothing-mens-linen-shirt.jpg',
    'APPROVED',
    NOW(),
    NOW()
)
ON CONFLICT (slug) DO UPDATE SET
    name = EXCLUDED.name,
    description = EXCLUDED.description,
    price = EXCLUDED.price,
    stock_quantity = EXCLUDED.stock_quantity,
    image_url = EXCLUDED.image_url,
    status = EXCLUDED.status,
    category_id = EXCLUDED.category_id,
    updated_at = NOW()
WHERE products.seller_id = EXCLUDED.seller_id OR products.seller_id IN (
    SELECT id FROM users WHERE email IN (
        'seller@technova.shopivo.demo',
        'seller@urbanstyle.shopivo.demo',
        'seller@homenest.shopivo.demo',
        'seller@beautybloom.shopivo.demo',
        'seller@fitzone.shopivo.demo',
        'r210724@rguktrkv.ac.in',
        'seller@securecommerce.dev'
    )
);

-- Product 14/101: Women's Pure Silk Saree with Blouse Piece — Kanjivaram Inspired
INSERT INTO products (
    seller_id,
    category_id,
    name,
    slug,
    description,
    price,
    stock_quantity,
    image_url,
    status,
    created_at,
    updated_at
) VALUES (
    (SELECT id FROM users WHERE email = 'seller@urbanstyle.shopivo.demo'),
    (SELECT id FROM categories WHERE slug = 'clothing'),
    'Women''s Pure Silk Saree with Blouse Piece — Kanjivaram Inspired',
    'womens-pure-silk-saree-kanjivaram',
    'Artisan-crafted rich mulberry art silk saree with ornate golden zari borders and intricately woven pallu. Comes with an unstitched coordinated 80cm blouse piece.',
    95.00,
    30,
    '/uploads/products/clothing-womens-silk-saree.jpg',
    'APPROVED',
    NOW(),
    NOW()
)
ON CONFLICT (slug) DO UPDATE SET
    name = EXCLUDED.name,
    description = EXCLUDED.description,
    price = EXCLUDED.price,
    stock_quantity = EXCLUDED.stock_quantity,
    image_url = EXCLUDED.image_url,
    status = EXCLUDED.status,
    category_id = EXCLUDED.category_id,
    updated_at = NOW()
WHERE products.seller_id = EXCLUDED.seller_id OR products.seller_id IN (
    SELECT id FROM users WHERE email IN (
        'seller@technova.shopivo.demo',
        'seller@urbanstyle.shopivo.demo',
        'seller@homenest.shopivo.demo',
        'seller@beautybloom.shopivo.demo',
        'seller@fitzone.shopivo.demo',
        'r210724@rguktrkv.ac.in',
        'seller@securecommerce.dev'
    )
);

-- Product 15/101: Unisex Oversized Graphic Hoodie — 380GSM Fleece
INSERT INTO products (
    seller_id,
    category_id,
    name,
    slug,
    description,
    price,
    stock_quantity,
    image_url,
    status,
    created_at,
    updated_at
) VALUES (
    (SELECT id FROM users WHERE email = 'seller@urbanstyle.shopivo.demo'),
    (SELECT id FROM categories WHERE slug = 'clothing'),
    'Unisex Oversized Graphic Hoodie — 380GSM Fleece',
    'unisex-oversized-graphic-hoodie',
    'Heavyweight 380 GSM fleece cotton-poly blend hoodie with kangaroo front pocket, drop shoulders, double-layered hood, and minimal contemporary streetwear screen print on back.',
    65.00,
    70,
    '/uploads/products/clothing-unisex-graphic-hoodie.jpg',
    'APPROVED',
    NOW(),
    NOW()
)
ON CONFLICT (slug) DO UPDATE SET
    name = EXCLUDED.name,
    description = EXCLUDED.description,
    price = EXCLUDED.price,
    stock_quantity = EXCLUDED.stock_quantity,
    image_url = EXCLUDED.image_url,
    status = EXCLUDED.status,
    category_id = EXCLUDED.category_id,
    updated_at = NOW()
WHERE products.seller_id = EXCLUDED.seller_id OR products.seller_id IN (
    SELECT id FROM users WHERE email IN (
        'seller@technova.shopivo.demo',
        'seller@urbanstyle.shopivo.demo',
        'seller@homenest.shopivo.demo',
        'seller@beautybloom.shopivo.demo',
        'seller@fitzone.shopivo.demo',
        'r210724@rguktrkv.ac.in',
        'seller@securecommerce.dev'
    )
);

-- Product 16/101: Women's Formal Blazer — Tailored Single Button
INSERT INTO products (
    seller_id,
    category_id,
    name,
    slug,
    description,
    price,
    stock_quantity,
    image_url,
    status,
    created_at,
    updated_at
) VALUES (
    (SELECT id FROM users WHERE email = 'seller@urbanstyle.shopivo.demo'),
    (SELECT id FROM categories WHERE slug = 'clothing'),
    'Women''s Formal Blazer — Tailored Single Button',
    'womens-formal-blazer-tailored',
    'Sharp structured single-button corporate blazer made with wrinkle-recovery suiting fabric. Features peaked lapels, silky inner lining, functional flap pockets, and back vent slit.',
    79.00,
    35,
    '/uploads/products/clothing-womens-formal-blazer.jpg',
    'APPROVED',
    NOW(),
    NOW()
)
ON CONFLICT (slug) DO UPDATE SET
    name = EXCLUDED.name,
    description = EXCLUDED.description,
    price = EXCLUDED.price,
    stock_quantity = EXCLUDED.stock_quantity,
    image_url = EXCLUDED.image_url,
    status = EXCLUDED.status,
    category_id = EXCLUDED.category_id,
    updated_at = NOW()
WHERE products.seller_id = EXCLUDED.seller_id OR products.seller_id IN (
    SELECT id FROM users WHERE email IN (
        'seller@technova.shopivo.demo',
        'seller@urbanstyle.shopivo.demo',
        'seller@homenest.shopivo.demo',
        'seller@beautybloom.shopivo.demo',
        'seller@fitzone.shopivo.demo',
        'r210724@rguktrkv.ac.in',
        'seller@securecommerce.dev'
    )
);

-- Product 17/101: Borosil Glass Storage Jar Set of 7 with Airtight Lids
INSERT INTO products (
    seller_id,
    category_id,
    name,
    slug,
    description,
    price,
    stock_quantity,
    image_url,
    status,
    created_at,
    updated_at
) VALUES (
    (SELECT id FROM users WHERE email = 'seller@homenest.shopivo.demo'),
    (SELECT id FROM categories WHERE slug = 'home-kitchen'),
    'Borosil Glass Storage Jar Set of 7 with Airtight Lids',
    'borosil-glass-storage-jar-set-7',
    '100% borosilicate glass food containers that are microwave, oven, freezer, and dishwasher safe. Includes BPA-free leak-proof locking lids with food-grade silicone seals.',
    69.00,
    45,
    '/uploads/products/home-borosil-glass-jar-set.jpg',
    'APPROVED',
    NOW(),
    NOW()
)
ON CONFLICT (slug) DO UPDATE SET
    name = EXCLUDED.name,
    description = EXCLUDED.description,
    price = EXCLUDED.price,
    stock_quantity = EXCLUDED.stock_quantity,
    image_url = EXCLUDED.image_url,
    status = EXCLUDED.status,
    category_id = EXCLUDED.category_id,
    updated_at = NOW()
WHERE products.seller_id = EXCLUDED.seller_id OR products.seller_id IN (
    SELECT id FROM users WHERE email IN (
        'seller@technova.shopivo.demo',
        'seller@urbanstyle.shopivo.demo',
        'seller@homenest.shopivo.demo',
        'seller@beautybloom.shopivo.demo',
        'seller@fitzone.shopivo.demo',
        'r210724@rguktrkv.ac.in',
        'seller@securecommerce.dev'
    )
);

-- Product 18/101: Prestige Svachh 5L Pressure Cooker with Deep Lid
INSERT INTO products (
    seller_id,
    category_id,
    name,
    slug,
    description,
    price,
    stock_quantity,
    image_url,
    status,
    created_at,
    updated_at
) VALUES (
    (SELECT id FROM users WHERE email = 'seller@homenest.shopivo.demo'),
    (SELECT id FROM categories WHERE slug = 'home-kitchen'),
    'Prestige Svachh 5L Pressure Cooker with Deep Lid',
    'prestige-svachh-5l-pressure-cooker',
    'Innovative Svachh spillage-control deep lid prevents starchy liquid frothing onto the stovetop. Features durable virgin aluminum construction, gas & induction compatible Alpha base.',
    79.00,
    35,
    '/uploads/products/home-prestige-pressure-cooker.jpg',
    'APPROVED',
    NOW(),
    NOW()
)
ON CONFLICT (slug) DO UPDATE SET
    name = EXCLUDED.name,
    description = EXCLUDED.description,
    price = EXCLUDED.price,
    stock_quantity = EXCLUDED.stock_quantity,
    image_url = EXCLUDED.image_url,
    status = EXCLUDED.status,
    category_id = EXCLUDED.category_id,
    updated_at = NOW()
WHERE products.seller_id = EXCLUDED.seller_id OR products.seller_id IN (
    SELECT id FROM users WHERE email IN (
        'seller@technova.shopivo.demo',
        'seller@urbanstyle.shopivo.demo',
        'seller@homenest.shopivo.demo',
        'seller@beautybloom.shopivo.demo',
        'seller@fitzone.shopivo.demo',
        'r210724@rguktrkv.ac.in',
        'seller@securecommerce.dev'
    )
);

-- Product 19/101: Nilkamal Orthopaedic Memory Foam Mattress 6-Inch King
INSERT INTO products (
    seller_id,
    category_id,
    name,
    slug,
    description,
    price,
    stock_quantity,
    image_url,
    status,
    created_at,
    updated_at
) VALUES (
    (SELECT id FROM users WHERE email = 'seller@homenest.shopivo.demo'),
    (SELECT id FROM categories WHERE slug = 'home-kitchen'),
    'Nilkamal Orthopaedic Memory Foam Mattress 6-Inch King',
    'nilkamal-orthopaedic-memory-foam-mattress',
    'Dual-layer spinal alignment technology with high-density rebonded support core and gel memory foam comfort top. Wrapped in breathable hypoallergenic knitted jacquard fabric.',
    99.00,
    15,
    '/uploads/products/home-nilkamal-memory-foam-mattress.jpg',
    'APPROVED',
    NOW(),
    NOW()
)
ON CONFLICT (slug) DO UPDATE SET
    name = EXCLUDED.name,
    description = EXCLUDED.description,
    price = EXCLUDED.price,
    stock_quantity = EXCLUDED.stock_quantity,
    image_url = EXCLUDED.image_url,
    status = EXCLUDED.status,
    category_id = EXCLUDED.category_id,
    updated_at = NOW()
WHERE products.seller_id = EXCLUDED.seller_id OR products.seller_id IN (
    SELECT id FROM users WHERE email IN (
        'seller@technova.shopivo.demo',
        'seller@urbanstyle.shopivo.demo',
        'seller@homenest.shopivo.demo',
        'seller@beautybloom.shopivo.demo',
        'seller@fitzone.shopivo.demo',
        'r210724@rguktrkv.ac.in',
        'seller@securecommerce.dev'
    )
);

-- Product 20/101: Philips Air Fryer HD9252 4.1L Digital
INSERT INTO products (
    seller_id,
    category_id,
    name,
    slug,
    description,
    price,
    stock_quantity,
    image_url,
    status,
    created_at,
    updated_at
) VALUES (
    (SELECT id FROM users WHERE email = 'seller@homenest.shopivo.demo'),
    (SELECT id FROM categories WHERE slug = 'home-kitchen'),
    'Philips Air Fryer HD9252 4.1L Digital',
    'philips-air-fryer-hd9252-digital',
    'Rapid Air technology circulates hot air to cook deliciously crispy food with up to 90% less fat. Touchscreen panel with 7 pre-set cooking programs and keep-warm function.',
    89.00,
    30,
    '/uploads/products/home-philips-air-fryer.jpg',
    'APPROVED',
    NOW(),
    NOW()
)
ON CONFLICT (slug) DO UPDATE SET
    name = EXCLUDED.name,
    description = EXCLUDED.description,
    price = EXCLUDED.price,
    stock_quantity = EXCLUDED.stock_quantity,
    image_url = EXCLUDED.image_url,
    status = EXCLUDED.status,
    category_id = EXCLUDED.category_id,
    updated_at = NOW()
WHERE products.seller_id = EXCLUDED.seller_id OR products.seller_id IN (
    SELECT id FROM users WHERE email IN (
        'seller@technova.shopivo.demo',
        'seller@urbanstyle.shopivo.demo',
        'seller@homenest.shopivo.demo',
        'seller@beautybloom.shopivo.demo',
        'seller@fitzone.shopivo.demo',
        'r210724@rguktrkv.ac.in',
        'seller@securecommerce.dev'
    )
);

-- Product 21/101: Godrej Interio 6-Piece Modular Kitchen Organiser Set
INSERT INTO products (
    seller_id,
    category_id,
    name,
    slug,
    description,
    price,
    stock_quantity,
    image_url,
    status,
    created_at,
    updated_at
) VALUES (
    (SELECT id FROM users WHERE email = 'seller@homenest.shopivo.demo'),
    (SELECT id FROM categories WHERE slug = 'home-kitchen'),
    'Godrej Interio 6-Piece Modular Kitchen Organiser Set',
    'godrej-interio-kitchen-organiser-set',
    'Food-grade BPA-free stackable drawer organizer bins with anti-skid silicone feet. Modular sizing keeps cutleries, spice packets, and cooking utensils neatly arranged.',
    49.00,
    60,
    '/uploads/products/home-godrej-kitchen-organiser.jpg',
    'APPROVED',
    NOW(),
    NOW()
)
ON CONFLICT (slug) DO UPDATE SET
    name = EXCLUDED.name,
    description = EXCLUDED.description,
    price = EXCLUDED.price,
    stock_quantity = EXCLUDED.stock_quantity,
    image_url = EXCLUDED.image_url,
    status = EXCLUDED.status,
    category_id = EXCLUDED.category_id,
    updated_at = NOW()
WHERE products.seller_id = EXCLUDED.seller_id OR products.seller_id IN (
    SELECT id FROM users WHERE email IN (
        'seller@technova.shopivo.demo',
        'seller@urbanstyle.shopivo.demo',
        'seller@homenest.shopivo.demo',
        'seller@beautybloom.shopivo.demo',
        'seller@fitzone.shopivo.demo',
        'r210724@rguktrkv.ac.in',
        'seller@securecommerce.dev'
    )
);

-- Product 22/101: Story@Home 450TC Egyptian Cotton Bedsheet Set — King
INSERT INTO products (
    seller_id,
    category_id,
    name,
    slug,
    description,
    price,
    stock_quantity,
    image_url,
    status,
    created_at,
    updated_at
) VALUES (
    (SELECT id FROM users WHERE email = 'seller@homenest.shopivo.demo'),
    (SELECT id FROM categories WHERE slug = 'home-kitchen'),
    'Story@Home 450TC Egyptian Cotton Bedsheet Set — King',
    'storyathome-450tc-egyptian-cotton-bedsheet',
    'Luxurious 450 thread count Egyptian satin weave king bedsheet with 2 matching envelope pillow covers. Silky smooth handfeel, fade-resistant reactive dyes, and deep corner pockets.',
    59.00,
    50,
    '/uploads/products/home-cotton-bedsheet-set.jpg',
    'APPROVED',
    NOW(),
    NOW()
)
ON CONFLICT (slug) DO UPDATE SET
    name = EXCLUDED.name,
    description = EXCLUDED.description,
    price = EXCLUDED.price,
    stock_quantity = EXCLUDED.stock_quantity,
    image_url = EXCLUDED.image_url,
    status = EXCLUDED.status,
    category_id = EXCLUDED.category_id,
    updated_at = NOW()
WHERE products.seller_id = EXCLUDED.seller_id OR products.seller_id IN (
    SELECT id FROM users WHERE email IN (
        'seller@technova.shopivo.demo',
        'seller@urbanstyle.shopivo.demo',
        'seller@homenest.shopivo.demo',
        'seller@beautybloom.shopivo.demo',
        'seller@fitzone.shopivo.demo',
        'r210724@rguktrkv.ac.in',
        'seller@securecommerce.dev'
    )
);

-- Product 23/101: iBell Prism 1.8L Stainless Steel Electric Kettle
INSERT INTO products (
    seller_id,
    category_id,
    name,
    slug,
    description,
    price,
    stock_quantity,
    image_url,
    status,
    created_at,
    updated_at
) VALUES (
    (SELECT id FROM users WHERE email = 'seller@homenest.shopivo.demo'),
    (SELECT id FROM categories WHERE slug = 'home-kitchen'),
    'iBell Prism 1.8L Stainless Steel Electric Kettle',
    'ibell-prism-electric-kettle-1-8l',
    '1500W rapid boil kettle with SUS304 food-grade stainless steel interior, 360-degree swivel cordless power base, automatic shut-off safety protection, and dry boil cutout.',
    45.00,
    65,
    '/uploads/products/home-ibell-electric-kettle.jpg',
    'APPROVED',
    NOW(),
    NOW()
)
ON CONFLICT (slug) DO UPDATE SET
    name = EXCLUDED.name,
    description = EXCLUDED.description,
    price = EXCLUDED.price,
    stock_quantity = EXCLUDED.stock_quantity,
    image_url = EXCLUDED.image_url,
    status = EXCLUDED.status,
    category_id = EXCLUDED.category_id,
    updated_at = NOW()
WHERE products.seller_id = EXCLUDED.seller_id OR products.seller_id IN (
    SELECT id FROM users WHERE email IN (
        'seller@technova.shopivo.demo',
        'seller@urbanstyle.shopivo.demo',
        'seller@homenest.shopivo.demo',
        'seller@beautybloom.shopivo.demo',
        'seller@fitzone.shopivo.demo',
        'r210724@rguktrkv.ac.in',
        'seller@securecommerce.dev'
    )
);

-- Product 24/101: Mamaearth Vitamin C Face Serum with Turmeric 30ml
INSERT INTO products (
    seller_id,
    category_id,
    name,
    slug,
    description,
    price,
    stock_quantity,
    image_url,
    status,
    created_at,
    updated_at
) VALUES (
    (SELECT id FROM users WHERE email = 'seller@beautybloom.shopivo.demo'),
    (SELECT id FROM categories WHERE slug = 'beauty-personal-care'),
    'Mamaearth Vitamin C Face Serum with Turmeric 30ml',
    'mamaearth-vitamin-c-face-serum-30ml',
    'Enriched with natural Vitamin C and Turmeric to illuminate dull skin, fade dark spots, and boost collagen production. Dermatologically tested, free of sulfates, parabens, and mineral oils.',
    39.00,
    85,
    '/uploads/products/beauty-mamaearth-vitamin-c-serum.jpg',
    'APPROVED',
    NOW(),
    NOW()
)
ON CONFLICT (slug) DO UPDATE SET
    name = EXCLUDED.name,
    description = EXCLUDED.description,
    price = EXCLUDED.price,
    stock_quantity = EXCLUDED.stock_quantity,
    image_url = EXCLUDED.image_url,
    status = EXCLUDED.status,
    category_id = EXCLUDED.category_id,
    updated_at = NOW()
WHERE products.seller_id = EXCLUDED.seller_id OR products.seller_id IN (
    SELECT id FROM users WHERE email IN (
        'seller@technova.shopivo.demo',
        'seller@urbanstyle.shopivo.demo',
        'seller@homenest.shopivo.demo',
        'seller@beautybloom.shopivo.demo',
        'seller@fitzone.shopivo.demo',
        'r210724@rguktrkv.ac.in',
        'seller@securecommerce.dev'
    )
);

-- Product 25/101: L'Oreal Paris Revitalift 1.5% Pure Hyaluronic Acid Serum 30ml
INSERT INTO products (
    seller_id,
    category_id,
    name,
    slug,
    description,
    price,
    stock_quantity,
    image_url,
    status,
    created_at,
    updated_at
) VALUES (
    (SELECT id FROM users WHERE email = 'seller@beautybloom.shopivo.demo'),
    (SELECT id FROM categories WHERE slug = 'beauty-personal-care'),
    'L''Oreal Paris Revitalift 1.5% Pure Hyaluronic Acid Serum 30ml',
    'loreal-revitalift-hyaluronic-acid-serum',
    'Intensive plumping facial serum with micro-hyaluronic acid molecules that penetrate deeply into skin layers. Instantly hydrates, visibly smooths fine lines, and restores radiant youthful bounce.',
    49.00,
    75,
    '/uploads/products/beauty-loreal-hyaluronic-acid-serum.jpg',
    'APPROVED',
    NOW(),
    NOW()
)
ON CONFLICT (slug) DO UPDATE SET
    name = EXCLUDED.name,
    description = EXCLUDED.description,
    price = EXCLUDED.price,
    stock_quantity = EXCLUDED.stock_quantity,
    image_url = EXCLUDED.image_url,
    status = EXCLUDED.status,
    category_id = EXCLUDED.category_id,
    updated_at = NOW()
WHERE products.seller_id = EXCLUDED.seller_id OR products.seller_id IN (
    SELECT id FROM users WHERE email IN (
        'seller@technova.shopivo.demo',
        'seller@urbanstyle.shopivo.demo',
        'seller@homenest.shopivo.demo',
        'seller@beautybloom.shopivo.demo',
        'seller@fitzone.shopivo.demo',
        'r210724@rguktrkv.ac.in',
        'seller@securecommerce.dev'
    )
);

-- Product 26/101: Forest Essentials Facial Ubtan Brightening Face Pack 100g
INSERT INTO products (
    seller_id,
    category_id,
    name,
    slug,
    description,
    price,
    stock_quantity,
    image_url,
    status,
    created_at,
    updated_at
) VALUES (
    (SELECT id FROM users WHERE email = 'seller@beautybloom.shopivo.demo'),
    (SELECT id FROM categories WHERE slug = 'beauty-personal-care'),
    'Forest Essentials Facial Ubtan Brightening Face Pack 100g',
    'forest-essentials-facial-ubtan-100g',
    'Traditional Ayurvedic formulation of hand-pounded sweet almonds, saffron, turmeric, and fenugreek seeds. Gently exfoliates dead cells, unclogs pores, and imparts natural golden radiance.',
    69.00,
    45,
    '/uploads/products/beauty-forest-essentials-ubtan.jpg',
    'APPROVED',
    NOW(),
    NOW()
)
ON CONFLICT (slug) DO UPDATE SET
    name = EXCLUDED.name,
    description = EXCLUDED.description,
    price = EXCLUDED.price,
    stock_quantity = EXCLUDED.stock_quantity,
    image_url = EXCLUDED.image_url,
    status = EXCLUDED.status,
    category_id = EXCLUDED.category_id,
    updated_at = NOW()
WHERE products.seller_id = EXCLUDED.seller_id OR products.seller_id IN (
    SELECT id FROM users WHERE email IN (
        'seller@technova.shopivo.demo',
        'seller@urbanstyle.shopivo.demo',
        'seller@homenest.shopivo.demo',
        'seller@beautybloom.shopivo.demo',
        'seller@fitzone.shopivo.demo',
        'r210724@rguktrkv.ac.in',
        'seller@securecommerce.dev'
    )
);

-- Product 27/101: Khadi Natural Keratin Repair Shampoo 300ml
INSERT INTO products (
    seller_id,
    category_id,
    name,
    slug,
    description,
    price,
    stock_quantity,
    image_url,
    status,
    created_at,
    updated_at
) VALUES (
    (SELECT id FROM users WHERE email = 'seller@beautybloom.shopivo.demo'),
    (SELECT id FROM categories WHERE slug = 'beauty-personal-care'),
    'Khadi Natural Keratin Repair Shampoo 300ml',
    'khadi-natural-keratin-repair-shampoo',
    'Sulfate-free herbal shampoo infused with vegetable keratin, amla, and bhringraj extracts. Restores damaged hair cuticles, controls frizz, and prevents split ends with natural herbal nourishment.',
    29.00,
    92,
    '/uploads/products/beauty-khadi-keratin-shampoo.jpg',
    'APPROVED',
    NOW(),
    NOW()
)
ON CONFLICT (slug) DO UPDATE SET
    name = EXCLUDED.name,
    description = EXCLUDED.description,
    price = EXCLUDED.price,
    stock_quantity = EXCLUDED.stock_quantity,
    image_url = EXCLUDED.image_url,
    status = EXCLUDED.status,
    category_id = EXCLUDED.category_id,
    updated_at = NOW()
WHERE products.seller_id = EXCLUDED.seller_id OR products.seller_id IN (
    SELECT id FROM users WHERE email IN (
        'seller@technova.shopivo.demo',
        'seller@urbanstyle.shopivo.demo',
        'seller@homenest.shopivo.demo',
        'seller@beautybloom.shopivo.demo',
        'seller@fitzone.shopivo.demo',
        'r210724@rguktrkv.ac.in',
        'seller@securecommerce.dev'
    )
);

-- Product 28/101: Biotique Bio Coconut Whitening and Brightening Cream 50g
INSERT INTO products (
    seller_id,
    category_id,
    name,
    slug,
    description,
    price,
    stock_quantity,
    image_url,
    status,
    created_at,
    updated_at
) VALUES (
    (SELECT id FROM users WHERE email = 'seller@beautybloom.shopivo.demo'),
    (SELECT id FROM categories WHERE slug = 'beauty-personal-care'),
    'Biotique Bio Coconut Whitening and Brightening Cream 50g',
    'biotique-bio-coconut-brightening-cream',
    '100% botanical extract cream blended with pure virgin coconut oil, dandelion, and manjistha. Fades sun tan, brightens uneven skin tone, and deeply moisturizes without greasy residue.',
    25.00,
    95,
    '/uploads/products/beauty-biotique-coconut-cream.jpg',
    'APPROVED',
    NOW(),
    NOW()
)
ON CONFLICT (slug) DO UPDATE SET
    name = EXCLUDED.name,
    description = EXCLUDED.description,
    price = EXCLUDED.price,
    stock_quantity = EXCLUDED.stock_quantity,
    image_url = EXCLUDED.image_url,
    status = EXCLUDED.status,
    category_id = EXCLUDED.category_id,
    updated_at = NOW()
WHERE products.seller_id = EXCLUDED.seller_id OR products.seller_id IN (
    SELECT id FROM users WHERE email IN (
        'seller@technova.shopivo.demo',
        'seller@urbanstyle.shopivo.demo',
        'seller@homenest.shopivo.demo',
        'seller@beautybloom.shopivo.demo',
        'seller@fitzone.shopivo.demo',
        'r210724@rguktrkv.ac.in',
        'seller@securecommerce.dev'
    )
);

-- Product 29/101: Sugar Cosmetics Matte Attack Transferproof Lipstick
INSERT INTO products (
    seller_id,
    category_id,
    name,
    slug,
    description,
    price,
    stock_quantity,
    image_url,
    status,
    created_at,
    updated_at
) VALUES (
    (SELECT id FROM users WHERE email = 'seller@beautybloom.shopivo.demo'),
    (SELECT id FROM categories WHERE slug = 'beauty-personal-care'),
    'Sugar Cosmetics Matte Attack Transferproof Lipstick',
    'sugar-cosmetics-matte-attack-lipstick',
    'Ultra-pigmented lightweight matte lipstick with zero-transfer staying power up to 12 hours. Enriched with jojoba oil to keep lips hydrated while delivering intense velvety color payoff.',
    35.00,
    80,
    '/uploads/products/beauty-sugar-matte-lipstick.jpg',
    'APPROVED',
    NOW(),
    NOW()
)
ON CONFLICT (slug) DO UPDATE SET
    name = EXCLUDED.name,
    description = EXCLUDED.description,
    price = EXCLUDED.price,
    stock_quantity = EXCLUDED.stock_quantity,
    image_url = EXCLUDED.image_url,
    status = EXCLUDED.status,
    category_id = EXCLUDED.category_id,
    updated_at = NOW()
WHERE products.seller_id = EXCLUDED.seller_id OR products.seller_id IN (
    SELECT id FROM users WHERE email IN (
        'seller@technova.shopivo.demo',
        'seller@urbanstyle.shopivo.demo',
        'seller@homenest.shopivo.demo',
        'seller@beautybloom.shopivo.demo',
        'seller@fitzone.shopivo.demo',
        'r210724@rguktrkv.ac.in',
        'seller@securecommerce.dev'
    )
);

-- Product 30/101: The Ordinary Niacinamide 10% + Zinc 1% Serum 30ml
INSERT INTO products (
    seller_id,
    category_id,
    name,
    slug,
    description,
    price,
    stock_quantity,
    image_url,
    status,
    created_at,
    updated_at
) VALUES (
    (SELECT id FROM users WHERE email = 'seller@beautybloom.shopivo.demo'),
    (SELECT id FROM categories WHERE slug = 'beauty-personal-care'),
    'The Ordinary Niacinamide 10% + Zinc 1% Serum 30ml',
    'the-ordinary-niacinamide-zinc-serum',
    'High-strength vitamin and mineral blemish formula with 10% pure Niacinamide and 1% Zinc PCA. Regulates sebum production, minimizes enlarged pores, and visibly clears skin congestion.',
    45.00,
    70,
    '/uploads/products/beauty-the-ordinary-niacinamide.jpg',
    'APPROVED',
    NOW(),
    NOW()
)
ON CONFLICT (slug) DO UPDATE SET
    name = EXCLUDED.name,
    description = EXCLUDED.description,
    price = EXCLUDED.price,
    stock_quantity = EXCLUDED.stock_quantity,
    image_url = EXCLUDED.image_url,
    status = EXCLUDED.status,
    category_id = EXCLUDED.category_id,
    updated_at = NOW()
WHERE products.seller_id = EXCLUDED.seller_id OR products.seller_id IN (
    SELECT id FROM users WHERE email IN (
        'seller@technova.shopivo.demo',
        'seller@urbanstyle.shopivo.demo',
        'seller@homenest.shopivo.demo',
        'seller@beautybloom.shopivo.demo',
        'seller@fitzone.shopivo.demo',
        'r210724@rguktrkv.ac.in',
        'seller@securecommerce.dev'
    )
);

-- Product 31/101: Nivia Storm Football Size 5 — Match Quality
INSERT INTO products (
    seller_id,
    category_id,
    name,
    slug,
    description,
    price,
    stock_quantity,
    image_url,
    status,
    created_at,
    updated_at
) VALUES (
    (SELECT id FROM users WHERE email = 'seller@fitzone.shopivo.demo'),
    (SELECT id FROM categories WHERE slug = 'sports-fitness'),
    'Nivia Storm Football Size 5 — Match Quality',
    'nivia-storm-football-size-5',
    'FIFA-standard 32-panel hand-stitched construction with abrasion-resistant PU outer casing, reinforced latex bladder for superior air retention, and stable aerodynamic trajectory.',
    39.00,
    70,
    '/uploads/products/sports-nivia-storm-football.jpg',
    'APPROVED',
    NOW(),
    NOW()
)
ON CONFLICT (slug) DO UPDATE SET
    name = EXCLUDED.name,
    description = EXCLUDED.description,
    price = EXCLUDED.price,
    stock_quantity = EXCLUDED.stock_quantity,
    image_url = EXCLUDED.image_url,
    status = EXCLUDED.status,
    category_id = EXCLUDED.category_id,
    updated_at = NOW()
WHERE products.seller_id = EXCLUDED.seller_id OR products.seller_id IN (
    SELECT id FROM users WHERE email IN (
        'seller@technova.shopivo.demo',
        'seller@urbanstyle.shopivo.demo',
        'seller@homenest.shopivo.demo',
        'seller@beautybloom.shopivo.demo',
        'seller@fitzone.shopivo.demo',
        'r210724@rguktrkv.ac.in',
        'seller@securecommerce.dev'
    )
);

-- Product 32/101: Yonex Nanoray Dynamic Series Badminton Racquet
INSERT INTO products (
    seller_id,
    category_id,
    name,
    slug,
    description,
    price,
    stock_quantity,
    image_url,
    status,
    created_at,
    updated_at
) VALUES (
    (SELECT id FROM users WHERE email = 'seller@fitzone.shopivo.demo'),
    (SELECT id FROM categories WHERE slug = 'sports-fitness'),
    'Yonex Nanoray Dynamic Series Badminton Racquet',
    'yonex-nanoray-badminton-racquet',
    'Head-light balance with Aero Frame geometry for lightning-fast swing recovery. High-modulus graphite shaft pre-strung to 24 lbs tension with full protective zip carrying cover.',
    59.00,
    55,
    '/uploads/products/sports-yonex-badminton-racquet.jpg',
    'APPROVED',
    NOW(),
    NOW()
)
ON CONFLICT (slug) DO UPDATE SET
    name = EXCLUDED.name,
    description = EXCLUDED.description,
    price = EXCLUDED.price,
    stock_quantity = EXCLUDED.stock_quantity,
    image_url = EXCLUDED.image_url,
    status = EXCLUDED.status,
    category_id = EXCLUDED.category_id,
    updated_at = NOW()
WHERE products.seller_id = EXCLUDED.seller_id OR products.seller_id IN (
    SELECT id FROM users WHERE email IN (
        'seller@technova.shopivo.demo',
        'seller@urbanstyle.shopivo.demo',
        'seller@homenest.shopivo.demo',
        'seller@beautybloom.shopivo.demo',
        'seller@fitzone.shopivo.demo',
        'r210724@rguktrkv.ac.in',
        'seller@securecommerce.dev'
    )
);

-- Product 33/101: Boldfit Premium Gym Gloves with Wrist Support
INSERT INTO products (
    seller_id,
    category_id,
    name,
    slug,
    description,
    price,
    stock_quantity,
    image_url,
    status,
    created_at,
    updated_at
) VALUES (
    (SELECT id FROM users WHERE email = 'seller@fitzone.shopivo.demo'),
    (SELECT id FROM categories WHERE slug = 'sports-fitness'),
    'Boldfit Premium Gym Gloves with Wrist Support',
    'boldfit-premium-gym-gloves-wrist-support',
    'Breathable mesh workout gloves with textured honeycomb silicone palm padding for maximum barbell grip. Includes 16-inch elastic integrated wrist wrap for heavy lifting stabilization.',
    29.00,
    90,
    '/uploads/products/sports-boldfit-gym-gloves.jpg',
    'APPROVED',
    NOW(),
    NOW()
)
ON CONFLICT (slug) DO UPDATE SET
    name = EXCLUDED.name,
    description = EXCLUDED.description,
    price = EXCLUDED.price,
    stock_quantity = EXCLUDED.stock_quantity,
    image_url = EXCLUDED.image_url,
    status = EXCLUDED.status,
    category_id = EXCLUDED.category_id,
    updated_at = NOW()
WHERE products.seller_id = EXCLUDED.seller_id OR products.seller_id IN (
    SELECT id FROM users WHERE email IN (
        'seller@technova.shopivo.demo',
        'seller@urbanstyle.shopivo.demo',
        'seller@homenest.shopivo.demo',
        'seller@beautybloom.shopivo.demo',
        'seller@fitzone.shopivo.demo',
        'r210724@rguktrkv.ac.in',
        'seller@securecommerce.dev'
    )
);

-- Product 34/101: Decathlon Kiprun KS900 Running Shoes — Men's
INSERT INTO products (
    seller_id,
    category_id,
    name,
    slug,
    description,
    price,
    stock_quantity,
    image_url,
    status,
    created_at,
    updated_at
) VALUES (
    (SELECT id FROM users WHERE email = 'seller@fitzone.shopivo.demo'),
    (SELECT id FROM categories WHERE slug = 'sports-fitness'),
    'Decathlon Kiprun KS900 Running Shoes — Men''s',
    'decathlon-kiprun-ks900-running-shoes',
    'High-cushioning long-distance road running shoes with M-FOAM responsive midsole. Engineered jacquard breathable mesh upper and durable grip rubber outsole suitable for 10K to marathon training.',
    89.00,
    35,
    '/uploads/products/sports-decathlon-running-shoes.jpg',
    'APPROVED',
    NOW(),
    NOW()
)
ON CONFLICT (slug) DO UPDATE SET
    name = EXCLUDED.name,
    description = EXCLUDED.description,
    price = EXCLUDED.price,
    stock_quantity = EXCLUDED.stock_quantity,
    image_url = EXCLUDED.image_url,
    status = EXCLUDED.status,
    category_id = EXCLUDED.category_id,
    updated_at = NOW()
WHERE products.seller_id = EXCLUDED.seller_id OR products.seller_id IN (
    SELECT id FROM users WHERE email IN (
        'seller@technova.shopivo.demo',
        'seller@urbanstyle.shopivo.demo',
        'seller@homenest.shopivo.demo',
        'seller@beautybloom.shopivo.demo',
        'seller@fitzone.shopivo.demo',
        'r210724@rguktrkv.ac.in',
        'seller@securecommerce.dev'
    )
);

-- Product 35/101: Healthgenie 90kg Capacity Digital Weighing Scale
INSERT INTO products (
    seller_id,
    category_id,
    name,
    slug,
    description,
    price,
    stock_quantity,
    image_url,
    status,
    created_at,
    updated_at
) VALUES (
    (SELECT id FROM users WHERE email = 'seller@fitzone.shopivo.demo'),
    (SELECT id FROM categories WHERE slug = 'sports-fitness'),
    'Healthgenie 90kg Capacity Digital Weighing Scale',
    'healthgenie-digital-weighing-scale',
    'Tempered 6mm safety glass personal bathroom scale with step-on auto-calibration, high-precision strain gauge sensors, backlit LCD display, and low battery overload indicator.',
    45.00,
    60,
    '/uploads/products/sports-healthgenie-weighing-scale.jpg',
    'APPROVED',
    NOW(),
    NOW()
)
ON CONFLICT (slug) DO UPDATE SET
    name = EXCLUDED.name,
    description = EXCLUDED.description,
    price = EXCLUDED.price,
    stock_quantity = EXCLUDED.stock_quantity,
    image_url = EXCLUDED.image_url,
    status = EXCLUDED.status,
    category_id = EXCLUDED.category_id,
    updated_at = NOW()
WHERE products.seller_id = EXCLUDED.seller_id OR products.seller_id IN (
    SELECT id FROM users WHERE email IN (
        'seller@technova.shopivo.demo',
        'seller@urbanstyle.shopivo.demo',
        'seller@homenest.shopivo.demo',
        'seller@beautybloom.shopivo.demo',
        'seller@fitzone.shopivo.demo',
        'r210724@rguktrkv.ac.in',
        'seller@securecommerce.dev'
    )
);

-- Product 36/101: Strauss Adjustable Dumbbell Set 10kg Pair with Bag
INSERT INTO products (
    seller_id,
    category_id,
    name,
    slug,
    description,
    price,
    stock_quantity,
    image_url,
    status,
    created_at,
    updated_at
) VALUES (
    (SELECT id FROM users WHERE email = 'seller@fitzone.shopivo.demo'),
    (SELECT id FROM categories WHERE slug = 'sports-fitness'),
    'Strauss Adjustable Dumbbell Set 10kg Pair with Bag',
    'strauss-adjustable-dumbbell-set-10kg',
    'Cast iron weight plates with electroplated rust-free chrome finish. Includes knurled slip-resistant dumbbell bars, star-lock safety collars, and a molded plastic travel case.',
    79.00,
    40,
    '/uploads/products/sports-strauss-dumbbell-set.jpg',
    'APPROVED',
    NOW(),
    NOW()
)
ON CONFLICT (slug) DO UPDATE SET
    name = EXCLUDED.name,
    description = EXCLUDED.description,
    price = EXCLUDED.price,
    stock_quantity = EXCLUDED.stock_quantity,
    image_url = EXCLUDED.image_url,
    status = EXCLUDED.status,
    category_id = EXCLUDED.category_id,
    updated_at = NOW()
WHERE products.seller_id = EXCLUDED.seller_id OR products.seller_id IN (
    SELECT id FROM users WHERE email IN (
        'seller@technova.shopivo.demo',
        'seller@urbanstyle.shopivo.demo',
        'seller@homenest.shopivo.demo',
        'seller@beautybloom.shopivo.demo',
        'seller@fitzone.shopivo.demo',
        'r210724@rguktrkv.ac.in',
        'seller@securecommerce.dev'
    )
);

-- Product 37/101: Cockatoo CFR-05 Skipping Rope with Counter — Adult
INSERT INTO products (
    seller_id,
    category_id,
    name,
    slug,
    description,
    price,
    stock_quantity,
    image_url,
    status,
    created_at,
    updated_at
) VALUES (
    (SELECT id FROM users WHERE email = 'seller@fitzone.shopivo.demo'),
    (SELECT id FROM categories WHERE slug = 'sports-fitness'),
    'Cockatoo CFR-05 Skipping Rope with Counter — Adult',
    'cockatoo-skipping-rope-counter',
    'Adjustable 9-foot PVC tangle-free jump rope with built-in 3-digit mechanical rotation counter. Ergonomic foam sweat-absorbent handles and 360-degree ball bearing pivot for rapid speed cardio.',
    19.00,
    100,
    '/uploads/products/sports-cockatoo-skipping-rope.jpg',
    'APPROVED',
    NOW(),
    NOW()
)
ON CONFLICT (slug) DO UPDATE SET
    name = EXCLUDED.name,
    description = EXCLUDED.description,
    price = EXCLUDED.price,
    stock_quantity = EXCLUDED.stock_quantity,
    image_url = EXCLUDED.image_url,
    status = EXCLUDED.status,
    category_id = EXCLUDED.category_id,
    updated_at = NOW()
WHERE products.seller_id = EXCLUDED.seller_id OR products.seller_id IN (
    SELECT id FROM users WHERE email IN (
        'seller@technova.shopivo.demo',
        'seller@urbanstyle.shopivo.demo',
        'seller@homenest.shopivo.demo',
        'seller@beautybloom.shopivo.demo',
        'seller@fitzone.shopivo.demo',
        'r210724@rguktrkv.ac.in',
        'seller@securecommerce.dev'
    )
);

-- Product 38/101: Herbal Aloe Vera Facial Cleanser & Toner 100ml
INSERT INTO products (
    seller_id,
    category_id,
    name,
    slug,
    description,
    price,
    stock_quantity,
    image_url,
    status,
    created_at,
    updated_at
) VALUES (
    (SELECT id FROM users WHERE email = 'seller@beautybloom.shopivo.demo'),
    (SELECT id FROM categories WHERE slug = 'beauty-personal-care'),
    'Herbal Aloe Vera Facial Cleanser & Toner 100ml',
    'herbal-aloe-vera-facial-cleanser-toner',
    'Gentle alcohol-free facial wash and calming toner formulated with 99% pure organic aloe vera gel, cucumber extract, and tea tree oil. Purifies impurities while maintaining natural skin pH.',
    29.00,
    100,
    '/uploads/products/beauty-aloe-vera-cleanser.jpg',
    'APPROVED',
    NOW(),
    NOW()
)
ON CONFLICT (slug) DO UPDATE SET
    name = EXCLUDED.name,
    description = EXCLUDED.description,
    price = EXCLUDED.price,
    stock_quantity = EXCLUDED.stock_quantity,
    image_url = EXCLUDED.image_url,
    status = EXCLUDED.status,
    category_id = EXCLUDED.category_id,
    updated_at = NOW()
WHERE products.seller_id = EXCLUDED.seller_id OR products.seller_id IN (
    SELECT id FROM users WHERE email IN (
        'seller@technova.shopivo.demo',
        'seller@urbanstyle.shopivo.demo',
        'seller@homenest.shopivo.demo',
        'seller@beautybloom.shopivo.demo',
        'seller@fitzone.shopivo.demo',
        'r210724@rguktrkv.ac.in',
        'seller@securecommerce.dev'
    )
);

-- Product 39/101: Atomic Habits by James Clear — Hardcover Edition
INSERT INTO products (
    seller_id,
    category_id,
    name,
    slug,
    description,
    price,
    stock_quantity,
    image_url,
    status,
    created_at,
    updated_at
) VALUES (
    (SELECT id FROM users WHERE email = 'seller@technova.shopivo.demo'),
    (SELECT id FROM categories WHERE slug = 'books-stationery'),
    'Atomic Habits by James Clear — Hardcover Edition',
    'atomic-habits-james-clear-hardcover',
    'The #1 New York Times bestseller detailing proven practical strategies to break bad habits and form good ones through incremental 1% daily changes. High quality archival hardcover binding.',
    39.00,
    85,
    '/uploads/products/books-atomic-habits.jpg',
    'APPROVED',
    NOW(),
    NOW()
)
ON CONFLICT (slug) DO UPDATE SET
    name = EXCLUDED.name,
    description = EXCLUDED.description,
    price = EXCLUDED.price,
    stock_quantity = EXCLUDED.stock_quantity,
    image_url = EXCLUDED.image_url,
    status = EXCLUDED.status,
    category_id = EXCLUDED.category_id,
    updated_at = NOW()
WHERE products.seller_id = EXCLUDED.seller_id OR products.seller_id IN (
    SELECT id FROM users WHERE email IN (
        'seller@technova.shopivo.demo',
        'seller@urbanstyle.shopivo.demo',
        'seller@homenest.shopivo.demo',
        'seller@beautybloom.shopivo.demo',
        'seller@fitzone.shopivo.demo',
        'r210724@rguktrkv.ac.in',
        'seller@securecommerce.dev'
    )
);

-- Product 40/101: Classic Hardcover Ruled Journal Notebook — 240 Pages
INSERT INTO products (
    seller_id,
    category_id,
    name,
    slug,
    description,
    price,
    stock_quantity,
    image_url,
    status,
    created_at,
    updated_at
) VALUES (
    (SELECT id FROM users WHERE email = 'seller@technova.shopivo.demo'),
    (SELECT id FROM categories WHERE slug = 'books-stationery'),
    'Classic Hardcover Ruled Journal Notebook — 240 Pages',
    'classic-hardcover-ruled-journal-notebook',
    'A5 faux-leather notebook with 100 GSM acid-free ink-proof paper, inner expandable pocket, ribbon bookmark, and elastic band closure. Ideal for bullet journaling and daily notes.',
    25.00,
    90,
    '/uploads/products/stationery-hardcover-ruled-journal.jpg',
    'APPROVED',
    NOW(),
    NOW()
)
ON CONFLICT (slug) DO UPDATE SET
    name = EXCLUDED.name,
    description = EXCLUDED.description,
    price = EXCLUDED.price,
    stock_quantity = EXCLUDED.stock_quantity,
    image_url = EXCLUDED.image_url,
    status = EXCLUDED.status,
    category_id = EXCLUDED.category_id,
    updated_at = NOW()
WHERE products.seller_id = EXCLUDED.seller_id OR products.seller_id IN (
    SELECT id FROM users WHERE email IN (
        'seller@technova.shopivo.demo',
        'seller@urbanstyle.shopivo.demo',
        'seller@homenest.shopivo.demo',
        'seller@beautybloom.shopivo.demo',
        'seller@fitzone.shopivo.demo',
        'r210724@rguktrkv.ac.in',
        'seller@securecommerce.dev'
    )
);

-- Product 41/101: Parker Jotter Stainless Steel Ballpoint Pen with Chrome Trim
INSERT INTO products (
    seller_id,
    category_id,
    name,
    slug,
    description,
    price,
    stock_quantity,
    image_url,
    status,
    created_at,
    updated_at
) VALUES (
    (SELECT id FROM users WHERE email = 'seller@technova.shopivo.demo'),
    (SELECT id FROM categories WHERE slug = 'books-stationery'),
    'Parker Jotter Stainless Steel Ballpoint Pen with Chrome Trim',
    'parker-jotter-ballpoint-pen',
    'Iconic stainless steel barrel with Parker''s signature arrow clip and satisfying click mechanism. Includes Quinkflow blue ballpoint refill for effortless smooth writing.',
    29.00,
    100,
    '/uploads/products/stationery-parker-jotter-pen.jpg',
    'APPROVED',
    NOW(),
    NOW()
)
ON CONFLICT (slug) DO UPDATE SET
    name = EXCLUDED.name,
    description = EXCLUDED.description,
    price = EXCLUDED.price,
    stock_quantity = EXCLUDED.stock_quantity,
    image_url = EXCLUDED.image_url,
    status = EXCLUDED.status,
    category_id = EXCLUDED.category_id,
    updated_at = NOW()
WHERE products.seller_id = EXCLUDED.seller_id OR products.seller_id IN (
    SELECT id FROM users WHERE email IN (
        'seller@technova.shopivo.demo',
        'seller@urbanstyle.shopivo.demo',
        'seller@homenest.shopivo.demo',
        'seller@beautybloom.shopivo.demo',
        'seller@fitzone.shopivo.demo',
        'r210724@rguktrkv.ac.in',
        'seller@securecommerce.dev'
    )
);

-- Product 42/101: The Psychology of Money by Morgan Housel
INSERT INTO products (
    seller_id,
    category_id,
    name,
    slug,
    description,
    price,
    stock_quantity,
    image_url,
    status,
    created_at,
    updated_at
) VALUES (
    (SELECT id FROM users WHERE email = 'seller@technova.shopivo.demo'),
    (SELECT id FROM categories WHERE slug = 'books-stationery'),
    'The Psychology of Money by Morgan Housel',
    'psychology-of-money-morgan-housel',
    'Timeless lessons on wealth, greed, and happiness. Morgan Housel shares 19 short stories exploring the strange ways people think about money and teaches how to manage your financial life better.',
    35.00,
    75,
    '/uploads/products/books-psychology-of-money.jpg',
    'APPROVED',
    NOW(),
    NOW()
)
ON CONFLICT (slug) DO UPDATE SET
    name = EXCLUDED.name,
    description = EXCLUDED.description,
    price = EXCLUDED.price,
    stock_quantity = EXCLUDED.stock_quantity,
    image_url = EXCLUDED.image_url,
    status = EXCLUDED.status,
    category_id = EXCLUDED.category_id,
    updated_at = NOW()
WHERE products.seller_id = EXCLUDED.seller_id OR products.seller_id IN (
    SELECT id FROM users WHERE email IN (
        'seller@technova.shopivo.demo',
        'seller@urbanstyle.shopivo.demo',
        'seller@homenest.shopivo.demo',
        'seller@beautybloom.shopivo.demo',
        'seller@fitzone.shopivo.demo',
        'r210724@rguktrkv.ac.in',
        'seller@securecommerce.dev'
    )
);

-- Product 43/101: Wooden Desk Organiser & Pen Stand with Drawer
INSERT INTO products (
    seller_id,
    category_id,
    name,
    slug,
    description,
    price,
    stock_quantity,
    image_url,
    status,
    created_at,
    updated_at
) VALUES (
    (SELECT id FROM users WHERE email = 'seller@homenest.shopivo.demo'),
    (SELECT id FROM categories WHERE slug = 'books-stationery'),
    'Wooden Desk Organiser & Pen Stand with Drawer',
    'wooden-desk-organiser-pen-stand',
    'Natural bamboo multi-tier desktop stationery organiser with 4 pen slots, smartphone resting dock, sticky note tray, and a slide-out drawer for paperclips and small accessories.',
    45.00,
    50,
    '/uploads/products/stationery-wooden-desk-organiser.jpg',
    'APPROVED',
    NOW(),
    NOW()
)
ON CONFLICT (slug) DO UPDATE SET
    name = EXCLUDED.name,
    description = EXCLUDED.description,
    price = EXCLUDED.price,
    stock_quantity = EXCLUDED.stock_quantity,
    image_url = EXCLUDED.image_url,
    status = EXCLUDED.status,
    category_id = EXCLUDED.category_id,
    updated_at = NOW()
WHERE products.seller_id = EXCLUDED.seller_id OR products.seller_id IN (
    SELECT id FROM users WHERE email IN (
        'seller@technova.shopivo.demo',
        'seller@urbanstyle.shopivo.demo',
        'seller@homenest.shopivo.demo',
        'seller@beautybloom.shopivo.demo',
        'seller@fitzone.shopivo.demo',
        'r210724@rguktrkv.ac.in',
        'seller@securecommerce.dev'
    )
);

-- Product 44/101: Faber-Castell 48 Triangular Watercolour Pencils Set
INSERT INTO products (
    seller_id,
    category_id,
    name,
    slug,
    description,
    price,
    stock_quantity,
    image_url,
    status,
    created_at,
    updated_at
) VALUES (
    (SELECT id FROM users WHERE email = 'seller@technova.shopivo.demo'),
    (SELECT id FROM categories WHERE slug = 'books-stationery'),
    'Faber-Castell 48 Triangular Watercolour Pencils Set',
    'faber-castell-watercolour-pencils-48',
    'Vibrant artist-grade water-soluble colored pencils with ergonomic triangular grip. Break-resistant SV bonded leads that dissolve easily with water for stunning watercolor painting effects.',
    49.00,
    60,
    '/uploads/products/stationery-faber-castell-pencils.jpg',
    'APPROVED',
    NOW(),
    NOW()
)
ON CONFLICT (slug) DO UPDATE SET
    name = EXCLUDED.name,
    description = EXCLUDED.description,
    price = EXCLUDED.price,
    stock_quantity = EXCLUDED.stock_quantity,
    image_url = EXCLUDED.image_url,
    status = EXCLUDED.status,
    category_id = EXCLUDED.category_id,
    updated_at = NOW()
WHERE products.seller_id = EXCLUDED.seller_id OR products.seller_id IN (
    SELECT id FROM users WHERE email IN (
        'seller@technova.shopivo.demo',
        'seller@urbanstyle.shopivo.demo',
        'seller@homenest.shopivo.demo',
        'seller@beautybloom.shopivo.demo',
        'seller@fitzone.shopivo.demo',
        'r210724@rguktrkv.ac.in',
        'seller@securecommerce.dev'
    )
);

-- Product 45/101: Deep Work by Cal Newport — Rules for Focused Success
INSERT INTO products (
    seller_id,
    category_id,
    name,
    slug,
    description,
    price,
    stock_quantity,
    image_url,
    status,
    created_at,
    updated_at
) VALUES (
    (SELECT id FROM users WHERE email = 'seller@technova.shopivo.demo'),
    (SELECT id FROM categories WHERE slug = 'books-stationery'),
    'Deep Work by Cal Newport — Rules for Focused Success',
    'deep-work-cal-newport',
    'Wall Street Journal business bestseller providing actionable framework to master cognitive focus in a distracted world and produce exceptional work in less time.',
    35.00,
    80,
    '/uploads/products/books-deep-work-cal-newport.jpg',
    'APPROVED',
    NOW(),
    NOW()
)
ON CONFLICT (slug) DO UPDATE SET
    name = EXCLUDED.name,
    description = EXCLUDED.description,
    price = EXCLUDED.price,
    stock_quantity = EXCLUDED.stock_quantity,
    image_url = EXCLUDED.image_url,
    status = EXCLUDED.status,
    category_id = EXCLUDED.category_id,
    updated_at = NOW()
WHERE products.seller_id = EXCLUDED.seller_id OR products.seller_id IN (
    SELECT id FROM users WHERE email IN (
        'seller@technova.shopivo.demo',
        'seller@urbanstyle.shopivo.demo',
        'seller@homenest.shopivo.demo',
        'seller@beautybloom.shopivo.demo',
        'seller@fitzone.shopivo.demo',
        'r210724@rguktrkv.ac.in',
        'seller@securecommerce.dev'
    )
);

-- Product 46/101: Adjustable Aluminum Ergonomic Book & Tablet Stand
INSERT INTO products (
    seller_id,
    category_id,
    name,
    slug,
    description,
    price,
    stock_quantity,
    image_url,
    status,
    created_at,
    updated_at
) VALUES (
    (SELECT id FROM users WHERE email = 'seller@technova.shopivo.demo'),
    (SELECT id FROM categories WHERE slug = 'books-stationery'),
    'Adjustable Aluminum Ergonomic Book & Tablet Stand',
    'adjustable-aluminum-book-tablet-stand',
    'Heavy-duty sandblasted aluminum reading rest with spring page clips, 360-degree rotating base, and height adjustments to eliminate neck strain during long study sessions.',
    55.00,
    40,
    '/uploads/products/stationery-aluminum-book-stand.jpg',
    'APPROVED',
    NOW(),
    NOW()
)
ON CONFLICT (slug) DO UPDATE SET
    name = EXCLUDED.name,
    description = EXCLUDED.description,
    price = EXCLUDED.price,
    stock_quantity = EXCLUDED.stock_quantity,
    image_url = EXCLUDED.image_url,
    status = EXCLUDED.status,
    category_id = EXCLUDED.category_id,
    updated_at = NOW()
WHERE products.seller_id = EXCLUDED.seller_id OR products.seller_id IN (
    SELECT id FROM users WHERE email IN (
        'seller@technova.shopivo.demo',
        'seller@urbanstyle.shopivo.demo',
        'seller@homenest.shopivo.demo',
        'seller@beautybloom.shopivo.demo',
        'seller@fitzone.shopivo.demo',
        'r210724@rguktrkv.ac.in',
        'seller@securecommerce.dev'
    )
);

-- Product 47/101: ChefPro 3-Piece Non-Stick Granite Cookware Set
INSERT INTO products (
    seller_id,
    category_id,
    name,
    slug,
    description,
    price,
    stock_quantity,
    image_url,
    status,
    created_at,
    updated_at
) VALUES (
    (SELECT id FROM users WHERE email = 'seller@homenest.shopivo.demo'),
    (SELECT id FROM categories WHERE slug = 'home-kitchen'),
    'ChefPro 3-Piece Non-Stick Granite Cookware Set',
    'chefpro-3-piece-nonstick-granite-set',
    'German stone granite coating free of PFOA, lead, and cadmium. Set includes 24cm frying pan, 24cm kadai with tempered glass lid, and 28cm flat dosa tawa compatible with induction and gas.',
    85.00,
    40,
    '/uploads/products/home-chefpro-cookware-set.jpg',
    'APPROVED',
    NOW(),
    NOW()
)
ON CONFLICT (slug) DO UPDATE SET
    name = EXCLUDED.name,
    description = EXCLUDED.description,
    price = EXCLUDED.price,
    stock_quantity = EXCLUDED.stock_quantity,
    image_url = EXCLUDED.image_url,
    status = EXCLUDED.status,
    category_id = EXCLUDED.category_id,
    updated_at = NOW()
WHERE products.seller_id = EXCLUDED.seller_id OR products.seller_id IN (
    SELECT id FROM users WHERE email IN (
        'seller@technova.shopivo.demo',
        'seller@urbanstyle.shopivo.demo',
        'seller@homenest.shopivo.demo',
        'seller@beautybloom.shopivo.demo',
        'seller@fitzone.shopivo.demo',
        'r210724@rguktrkv.ac.in',
        'seller@securecommerce.dev'
    )
);

-- Product 48/101: Vessel 6mm Eco-Friendly TPE Anti-Slip Yoga Mat
INSERT INTO products (
    seller_id,
    category_id,
    name,
    slug,
    description,
    price,
    stock_quantity,
    image_url,
    status,
    created_at,
    updated_at
) VALUES (
    (SELECT id FROM users WHERE email = 'seller@fitzone.shopivo.demo'),
    (SELECT id FROM categories WHERE slug = 'sports-fitness'),
    'Vessel 6mm Eco-Friendly TPE Anti-Slip Yoga Mat',
    'vessel-eco-friendly-tpe-yoga-mat',
    'Dual-layer textured non-slip TPE yoga mat with body alignment position lines. High density 6mm cushioning protects joints, water-resistant closed-cell surface with carrying strap.',
    49.00,
    50,
    '/uploads/products/sports-eco-friendly-yoga-mat.jpg',
    'APPROVED',
    NOW(),
    NOW()
)
ON CONFLICT (slug) DO UPDATE SET
    name = EXCLUDED.name,
    description = EXCLUDED.description,
    price = EXCLUDED.price,
    stock_quantity = EXCLUDED.stock_quantity,
    image_url = EXCLUDED.image_url,
    status = EXCLUDED.status,
    category_id = EXCLUDED.category_id,
    updated_at = NOW()
WHERE products.seller_id = EXCLUDED.seller_id OR products.seller_id IN (
    SELECT id FROM users WHERE email IN (
        'seller@technova.shopivo.demo',
        'seller@urbanstyle.shopivo.demo',
        'seller@homenest.shopivo.demo',
        'seller@beautybloom.shopivo.demo',
        'seller@fitzone.shopivo.demo',
        'r210724@rguktrkv.ac.in',
        'seller@securecommerce.dev'
    )
);

-- Product 49/101: Nike Revolution 6 Next Nature Running Shoes — Men's
INSERT INTO products (
    seller_id,
    category_id,
    name,
    slug,
    description,
    price,
    stock_quantity,
    image_url,
    status,
    created_at,
    updated_at
) VALUES (
    (SELECT id FROM users WHERE email = 'seller@urbanstyle.shopivo.demo'),
    (SELECT id FROM categories WHERE slug = 'footwear'),
    'Nike Revolution 6 Next Nature Running Shoes — Men''s',
    'nike-revolution-6-running-shoes',
    'Breathable engineered mesh upper made with at least 20% recycled materials. Soft foam midsole delivers a smooth stable ride, while computer-generated generative traction outsole grips road surfaces.',
    89.00,
    45,
    '/uploads/products/footwear-nike-running-shoes.jpg',
    'APPROVED',
    NOW(),
    NOW()
)
ON CONFLICT (slug) DO UPDATE SET
    name = EXCLUDED.name,
    description = EXCLUDED.description,
    price = EXCLUDED.price,
    stock_quantity = EXCLUDED.stock_quantity,
    image_url = EXCLUDED.image_url,
    status = EXCLUDED.status,
    category_id = EXCLUDED.category_id,
    updated_at = NOW()
WHERE products.seller_id = EXCLUDED.seller_id OR products.seller_id IN (
    SELECT id FROM users WHERE email IN (
        'seller@technova.shopivo.demo',
        'seller@urbanstyle.shopivo.demo',
        'seller@homenest.shopivo.demo',
        'seller@beautybloom.shopivo.demo',
        'seller@fitzone.shopivo.demo',
        'r210724@rguktrkv.ac.in',
        'seller@securecommerce.dev'
    )
);

-- Product 50/101: Puma Smash v2 Classic Leather Sneakers — Unisex
INSERT INTO products (
    seller_id,
    category_id,
    name,
    slug,
    description,
    price,
    stock_quantity,
    image_url,
    status,
    created_at,
    updated_at
) VALUES (
    (SELECT id FROM users WHERE email = 'seller@urbanstyle.shopivo.demo'),
    (SELECT id FROM categories WHERE slug = 'footwear'),
    'Puma Smash v2 Classic Leather Sneakers — Unisex',
    'puma-smash-v2-classic-leather-sneakers',
    'Tennis-inspired clean low-profile silhouette with soft leather upper and iconic Puma Formstrip. Features SoftFoam+ cushioned sockliner for supreme step-in comfort and durable gum rubber sole.',
    69.00,
    60,
    '/uploads/products/footwear-puma-classic-sneakers.jpg',
    'APPROVED',
    NOW(),
    NOW()
)
ON CONFLICT (slug) DO UPDATE SET
    name = EXCLUDED.name,
    description = EXCLUDED.description,
    price = EXCLUDED.price,
    stock_quantity = EXCLUDED.stock_quantity,
    image_url = EXCLUDED.image_url,
    status = EXCLUDED.status,
    category_id = EXCLUDED.category_id,
    updated_at = NOW()
WHERE products.seller_id = EXCLUDED.seller_id OR products.seller_id IN (
    SELECT id FROM users WHERE email IN (
        'seller@technova.shopivo.demo',
        'seller@urbanstyle.shopivo.demo',
        'seller@homenest.shopivo.demo',
        'seller@beautybloom.shopivo.demo',
        'seller@fitzone.shopivo.demo',
        'r210724@rguktrkv.ac.in',
        'seller@securecommerce.dev'
    )
);

-- Product 51/101: Woodland Men's Camel Brown Leather Casual Loafers
INSERT INTO products (
    seller_id,
    category_id,
    name,
    slug,
    description,
    price,
    stock_quantity,
    image_url,
    status,
    created_at,
    updated_at
) VALUES (
    (SELECT id FROM users WHERE email = 'seller@urbanstyle.shopivo.demo'),
    (SELECT id FROM categories WHERE slug = 'footwear'),
    'Woodland Men''s Camel Brown Leather Casual Loafers',
    'woodland-camel-brown-leather-loafers',
    'Genuine nubuck leather slip-on boat shoes with hand-stitched moccasin toe detail. Heavy grooved rubber lug sole ensures non-slip traction on rugged urban and outdoor terrain.',
    85.00,
    35,
    '/uploads/products/footwear-woodland-leather-loafers.jpg',
    'APPROVED',
    NOW(),
    NOW()
)
ON CONFLICT (slug) DO UPDATE SET
    name = EXCLUDED.name,
    description = EXCLUDED.description,
    price = EXCLUDED.price,
    stock_quantity = EXCLUDED.stock_quantity,
    image_url = EXCLUDED.image_url,
    status = EXCLUDED.status,
    category_id = EXCLUDED.category_id,
    updated_at = NOW()
WHERE products.seller_id = EXCLUDED.seller_id OR products.seller_id IN (
    SELECT id FROM users WHERE email IN (
        'seller@technova.shopivo.demo',
        'seller@urbanstyle.shopivo.demo',
        'seller@homenest.shopivo.demo',
        'seller@beautybloom.shopivo.demo',
        'seller@fitzone.shopivo.demo',
        'r210724@rguktrkv.ac.in',
        'seller@securecommerce.dev'
    )
);

-- Product 52/101: Clarks Tilden Walk Formal Oxford Derby Shoes
INSERT INTO products (
    seller_id,
    category_id,
    name,
    slug,
    description,
    price,
    stock_quantity,
    image_url,
    status,
    created_at,
    updated_at
) VALUES (
    (SELECT id FROM users WHERE email = 'seller@urbanstyle.shopivo.demo'),
    (SELECT id FROM categories WHERE slug = 'footwear'),
    'Clarks Tilden Walk Formal Oxford Derby Shoes',
    'clarks-tilden-walk-formal-derby-shoes',
    'Polished full-grain black leather formal lace-up shoes with square toe design. OrthoLite footbed with Cushion Soft technology absorbs impact for fatigue-free boardroom days.',
    95.00,
    30,
    '/uploads/products/footwear-clarks-formal-derby.jpg',
    'APPROVED',
    NOW(),
    NOW()
)
ON CONFLICT (slug) DO UPDATE SET
    name = EXCLUDED.name,
    description = EXCLUDED.description,
    price = EXCLUDED.price,
    stock_quantity = EXCLUDED.stock_quantity,
    image_url = EXCLUDED.image_url,
    status = EXCLUDED.status,
    category_id = EXCLUDED.category_id,
    updated_at = NOW()
WHERE products.seller_id = EXCLUDED.seller_id OR products.seller_id IN (
    SELECT id FROM users WHERE email IN (
        'seller@technova.shopivo.demo',
        'seller@urbanstyle.shopivo.demo',
        'seller@homenest.shopivo.demo',
        'seller@beautybloom.shopivo.demo',
        'seller@fitzone.shopivo.demo',
        'r210724@rguktrkv.ac.in',
        'seller@securecommerce.dev'
    )
);

-- Product 53/101: Crocs Classic Unisex Lightweight Clogs
INSERT INTO products (
    seller_id,
    category_id,
    name,
    slug,
    description,
    price,
    stock_quantity,
    image_url,
    status,
    created_at,
    updated_at
) VALUES (
    (SELECT id FROM users WHERE email = 'seller@urbanstyle.shopivo.demo'),
    (SELECT id FROM categories WHERE slug = 'footwear'),
    'Crocs Classic Unisex Lightweight Clogs',
    'crocs-classic-unisex-lightweight-clogs',
    'The iconic lightweight comfort clogs crafted from water-friendly Croslite foam. Ventilation ports shed water and debris, while pivoting heel straps provide a secure stay-on fit.',
    49.00,
    75,
    '/uploads/products/footwear-crocs-classic-clogs.jpg',
    'APPROVED',
    NOW(),
    NOW()
)
ON CONFLICT (slug) DO UPDATE SET
    name = EXCLUDED.name,
    description = EXCLUDED.description,
    price = EXCLUDED.price,
    stock_quantity = EXCLUDED.stock_quantity,
    image_url = EXCLUDED.image_url,
    status = EXCLUDED.status,
    category_id = EXCLUDED.category_id,
    updated_at = NOW()
WHERE products.seller_id = EXCLUDED.seller_id OR products.seller_id IN (
    SELECT id FROM users WHERE email IN (
        'seller@technova.shopivo.demo',
        'seller@urbanstyle.shopivo.demo',
        'seller@homenest.shopivo.demo',
        'seller@beautybloom.shopivo.demo',
        'seller@fitzone.shopivo.demo',
        'r210724@rguktrkv.ac.in',
        'seller@securecommerce.dev'
    )
);

-- Product 54/101: Bata Comfit Cushioned Walking Sandals — Men's
INSERT INTO products (
    seller_id,
    category_id,
    name,
    slug,
    description,
    price,
    stock_quantity,
    image_url,
    status,
    created_at,
    updated_at
) VALUES (
    (SELECT id FROM users WHERE email = 'seller@urbanstyle.shopivo.demo'),
    (SELECT id FROM categories WHERE slug = 'footwear'),
    'Bata Comfit Cushioned Walking Sandals — Men''s',
    'bata-comfit-cushioned-walking-sandals',
    'Ergonomic everyday sandals with adjustable triple hook-and-loop velcro straps. High-density contoured EVA footbed with shock-absorbing arch support for relaxed everyday walking.',
    39.00,
    80,
    '/uploads/products/footwear-bata-walking-sandals.jpg',
    'APPROVED',
    NOW(),
    NOW()
)
ON CONFLICT (slug) DO UPDATE SET
    name = EXCLUDED.name,
    description = EXCLUDED.description,
    price = EXCLUDED.price,
    stock_quantity = EXCLUDED.stock_quantity,
    image_url = EXCLUDED.image_url,
    status = EXCLUDED.status,
    category_id = EXCLUDED.category_id,
    updated_at = NOW()
WHERE products.seller_id = EXCLUDED.seller_id OR products.seller_id IN (
    SELECT id FROM users WHERE email IN (
        'seller@technova.shopivo.demo',
        'seller@urbanstyle.shopivo.demo',
        'seller@homenest.shopivo.demo',
        'seller@beautybloom.shopivo.demo',
        'seller@fitzone.shopivo.demo',
        'r210724@rguktrkv.ac.in',
        'seller@securecommerce.dev'
    )
);

-- Product 55/101: Women's Pointed Toe Block Heel Pumps — Nude Tan
INSERT INTO products (
    seller_id,
    category_id,
    name,
    slug,
    description,
    price,
    stock_quantity,
    image_url,
    status,
    created_at,
    updated_at
) VALUES (
    (SELECT id FROM users WHERE email = 'seller@urbanstyle.shopivo.demo'),
    (SELECT id FROM categories WHERE slug = 'footwear'),
    'Women''s Pointed Toe Block Heel Pumps — Nude Tan',
    'womens-pointed-toe-block-heel-pumps',
    'Sophisticated pointed-toe dress shoes featuring a sturdy 2.5-inch block heel, faux-suede upper, memory foam padded insole, and anti-slip rubber outsole for effortless chic style.',
    59.00,
    50,
    '/uploads/products/footwear-womens-block-heel-pumps.jpg',
    'APPROVED',
    NOW(),
    NOW()
)
ON CONFLICT (slug) DO UPDATE SET
    name = EXCLUDED.name,
    description = EXCLUDED.description,
    price = EXCLUDED.price,
    stock_quantity = EXCLUDED.stock_quantity,
    image_url = EXCLUDED.image_url,
    status = EXCLUDED.status,
    category_id = EXCLUDED.category_id,
    updated_at = NOW()
WHERE products.seller_id = EXCLUDED.seller_id OR products.seller_id IN (
    SELECT id FROM users WHERE email IN (
        'seller@technova.shopivo.demo',
        'seller@urbanstyle.shopivo.demo',
        'seller@homenest.shopivo.demo',
        'seller@beautybloom.shopivo.demo',
        'seller@fitzone.shopivo.demo',
        'r210724@rguktrkv.ac.in',
        'seller@securecommerce.dev'
    )
);

-- Product 56/101: Sparx Breathable Slip-On Mesh Walking Shoes
INSERT INTO products (
    seller_id,
    category_id,
    name,
    slug,
    description,
    price,
    stock_quantity,
    image_url,
    status,
    created_at,
    updated_at
) VALUES (
    (SELECT id FROM users WHERE email = 'seller@urbanstyle.shopivo.demo'),
    (SELECT id FROM categories WHERE slug = 'footwear'),
    'Sparx Breathable Slip-On Mesh Walking Shoes',
    'sparx-breathable-slip-on-walking-shoes',
    'Ultra-lightweight sock-style knit sneaker with pull-on collar and padded heel counter. Flexible grooved phylon sole provides featherlight step bounce for gym, errands, and walking.',
    35.00,
    90,
    '/uploads/products/footwear-sparx-slip-on-shoes.jpg',
    'APPROVED',
    NOW(),
    NOW()
)
ON CONFLICT (slug) DO UPDATE SET
    name = EXCLUDED.name,
    description = EXCLUDED.description,
    price = EXCLUDED.price,
    stock_quantity = EXCLUDED.stock_quantity,
    image_url = EXCLUDED.image_url,
    status = EXCLUDED.status,
    category_id = EXCLUDED.category_id,
    updated_at = NOW()
WHERE products.seller_id = EXCLUDED.seller_id OR products.seller_id IN (
    SELECT id FROM users WHERE email IN (
        'seller@technova.shopivo.demo',
        'seller@urbanstyle.shopivo.demo',
        'seller@homenest.shopivo.demo',
        'seller@beautybloom.shopivo.demo',
        'seller@fitzone.shopivo.demo',
        'r210724@rguktrkv.ac.in',
        'seller@securecommerce.dev'
    )
);

-- Product 57/101: Fossil Grant Chronograph Dark Brown Leather Watch
INSERT INTO products (
    seller_id,
    category_id,
    name,
    slug,
    description,
    price,
    stock_quantity,
    image_url,
    status,
    created_at,
    updated_at
) VALUES (
    (SELECT id FROM users WHERE email = 'seller@fitzone.shopivo.demo'),
    (SELECT id FROM categories WHERE slug = 'watches'),
    'Fossil Grant Chronograph Dark Brown Leather Watch',
    'fossil-grant-chronograph-leather-watch',
    'Vintage-inspired Roman numeral dial with 3 sub-dials for 24-hour, 30-minute, and 60-second stopwatch functions. 44mm stainless steel case with genuine supple dark brown leather strap.',
    89.00,
    40,
    '/uploads/products/watches-fossil-chronograph-leather.jpg',
    'APPROVED',
    NOW(),
    NOW()
)
ON CONFLICT (slug) DO UPDATE SET
    name = EXCLUDED.name,
    description = EXCLUDED.description,
    price = EXCLUDED.price,
    stock_quantity = EXCLUDED.stock_quantity,
    image_url = EXCLUDED.image_url,
    status = EXCLUDED.status,
    category_id = EXCLUDED.category_id,
    updated_at = NOW()
WHERE products.seller_id = EXCLUDED.seller_id OR products.seller_id IN (
    SELECT id FROM users WHERE email IN (
        'seller@technova.shopivo.demo',
        'seller@urbanstyle.shopivo.demo',
        'seller@homenest.shopivo.demo',
        'seller@beautybloom.shopivo.demo',
        'seller@fitzone.shopivo.demo',
        'r210724@rguktrkv.ac.in',
        'seller@securecommerce.dev'
    )
);

-- Product 58/101: Casio Vintage Digital Gold Mesh Strap Watch A168WG
INSERT INTO products (
    seller_id,
    category_id,
    name,
    slug,
    description,
    price,
    stock_quantity,
    image_url,
    status,
    created_at,
    updated_at
) VALUES (
    (SELECT id FROM users WHERE email = 'seller@fitzone.shopivo.demo'),
    (SELECT id FROM categories WHERE slug = 'watches'),
    'Casio Vintage Digital Gold Mesh Strap Watch A168WG',
    'casio-vintage-digital-gold-mesh-watch',
    'Retro classic digital timepiece with gold-tone stainless steel case and adjustable mesh bracelet. Features ElectroLuminescence backlight, 1/100s stopwatch, daily alarm, and auto-calendar.',
    49.00,
    70,
    '/uploads/products/watches-casio-vintage-gold.jpg',
    'APPROVED',
    NOW(),
    NOW()
)
ON CONFLICT (slug) DO UPDATE SET
    name = EXCLUDED.name,
    description = EXCLUDED.description,
    price = EXCLUDED.price,
    stock_quantity = EXCLUDED.stock_quantity,
    image_url = EXCLUDED.image_url,
    status = EXCLUDED.status,
    category_id = EXCLUDED.category_id,
    updated_at = NOW()
WHERE products.seller_id = EXCLUDED.seller_id OR products.seller_id IN (
    SELECT id FROM users WHERE email IN (
        'seller@technova.shopivo.demo',
        'seller@urbanstyle.shopivo.demo',
        'seller@homenest.shopivo.demo',
        'seller@beautybloom.shopivo.demo',
        'seller@fitzone.shopivo.demo',
        'r210724@rguktrkv.ac.in',
        'seller@securecommerce.dev'
    )
);

-- Product 59/101: Titan Workwear Silver Dial Analog Watch with Date
INSERT INTO products (
    seller_id,
    category_id,
    name,
    slug,
    description,
    price,
    stock_quantity,
    image_url,
    status,
    created_at,
    updated_at
) VALUES (
    (SELECT id FROM users WHERE email = 'seller@fitzone.shopivo.demo'),
    (SELECT id FROM categories WHERE slug = 'watches'),
    'Titan Workwear Silver Dial Analog Watch with Date',
    'titan-workwear-silver-dial-analog-watch',
    'Sophisticated sunray silver dial with sleek metallic indices and 3 o''clock date aperture. Solid stainless steel link bracelet with butterfly deployant clasp and 50m water resistance.',
    65.00,
    55,
    '/uploads/products/watches-titan-workwear-analog.jpg',
    'APPROVED',
    NOW(),
    NOW()
)
ON CONFLICT (slug) DO UPDATE SET
    name = EXCLUDED.name,
    description = EXCLUDED.description,
    price = EXCLUDED.price,
    stock_quantity = EXCLUDED.stock_quantity,
    image_url = EXCLUDED.image_url,
    status = EXCLUDED.status,
    category_id = EXCLUDED.category_id,
    updated_at = NOW()
WHERE products.seller_id = EXCLUDED.seller_id OR products.seller_id IN (
    SELECT id FROM users WHERE email IN (
        'seller@technova.shopivo.demo',
        'seller@urbanstyle.shopivo.demo',
        'seller@homenest.shopivo.demo',
        'seller@beautybloom.shopivo.demo',
        'seller@fitzone.shopivo.demo',
        'r210724@rguktrkv.ac.in',
        'seller@securecommerce.dev'
    )
);

-- Product 60/101: Timex Expedition Scout Rugged Military Field Watch
INSERT INTO products (
    seller_id,
    category_id,
    name,
    slug,
    description,
    price,
    stock_quantity,
    image_url,
    status,
    created_at,
    updated_at
) VALUES (
    (SELECT id FROM users WHERE email = 'seller@fitzone.shopivo.demo'),
    (SELECT id FROM categories WHERE slug = 'watches'),
    'Timex Expedition Scout Rugged Military Field Watch',
    'timex-expedition-scout-field-watch',
    'Outdoor military-inspired timepiece with durable black brass case, INDIGLO night-light dial, luminous hands, 24-hour military time markers, and durable ballistic nylon webbing strap.',
    55.00,
    60,
    '/uploads/products/watches-timex-expedition-scout.jpg',
    'APPROVED',
    NOW(),
    NOW()
)
ON CONFLICT (slug) DO UPDATE SET
    name = EXCLUDED.name,
    description = EXCLUDED.description,
    price = EXCLUDED.price,
    stock_quantity = EXCLUDED.stock_quantity,
    image_url = EXCLUDED.image_url,
    status = EXCLUDED.status,
    category_id = EXCLUDED.category_id,
    updated_at = NOW()
WHERE products.seller_id = EXCLUDED.seller_id OR products.seller_id IN (
    SELECT id FROM users WHERE email IN (
        'seller@technova.shopivo.demo',
        'seller@urbanstyle.shopivo.demo',
        'seller@homenest.shopivo.demo',
        'seller@beautybloom.shopivo.demo',
        'seller@fitzone.shopivo.demo',
        'r210724@rguktrkv.ac.in',
        'seller@securecommerce.dev'
    )
);

-- Product 61/101: Noise ColorFit Pulse 3 AMOLED Smartwatch 1.96-Inch
INSERT INTO products (
    seller_id,
    category_id,
    name,
    slug,
    description,
    price,
    stock_quantity,
    image_url,
    status,
    created_at,
    updated_at
) VALUES (
    (SELECT id FROM users WHERE email = 'seller@technova.shopivo.demo'),
    (SELECT id FROM categories WHERE slug = 'watches'),
    'Noise ColorFit Pulse 3 AMOLED Smartwatch 1.96-Inch',
    'noise-colorfit-pulse-3-smartwatch',
    'Vibrant 1.96-inch curved AMOLED display with 500 nits brightness, Bluetooth single-chip calling, Tru Sync continuous heart rate & SpO2 tracking, and 100+ cloud watch faces.',
    75.00,
    50,
    '/uploads/products/watches-noise-colorfit-pulse-smartwatch.jpg',
    'APPROVED',
    NOW(),
    NOW()
)
ON CONFLICT (slug) DO UPDATE SET
    name = EXCLUDED.name,
    description = EXCLUDED.description,
    price = EXCLUDED.price,
    stock_quantity = EXCLUDED.stock_quantity,
    image_url = EXCLUDED.image_url,
    status = EXCLUDED.status,
    category_id = EXCLUDED.category_id,
    updated_at = NOW()
WHERE products.seller_id = EXCLUDED.seller_id OR products.seller_id IN (
    SELECT id FROM users WHERE email IN (
        'seller@technova.shopivo.demo',
        'seller@urbanstyle.shopivo.demo',
        'seller@homenest.shopivo.demo',
        'seller@beautybloom.shopivo.demo',
        'seller@fitzone.shopivo.demo',
        'r210724@rguktrkv.ac.in',
        'seller@securecommerce.dev'
    )
);

-- Product 62/101: Daniel Wellington Classic Sheffield Rose Gold Watch
INSERT INTO products (
    seller_id,
    category_id,
    name,
    slug,
    description,
    price,
    stock_quantity,
    image_url,
    status,
    created_at,
    updated_at
) VALUES (
    (SELECT id FROM users WHERE email = 'seller@fitzone.shopivo.demo'),
    (SELECT id FROM categories WHERE slug = 'watches'),
    'Daniel Wellington Classic Sheffield Rose Gold Watch',
    'daniel-wellington-classic-sheffield-rose-gold',
    'Ultra-thin 6mm rose gold plated case framing an eggshell white dial with minimalist baton hour markers. Interchangeable genuine Italian black leather band with buckle closure.',
    79.00,
    45,
    '/uploads/products/watches-daniel-wellington-sheffield.jpg',
    'APPROVED',
    NOW(),
    NOW()
)
ON CONFLICT (slug) DO UPDATE SET
    name = EXCLUDED.name,
    description = EXCLUDED.description,
    price = EXCLUDED.price,
    stock_quantity = EXCLUDED.stock_quantity,
    image_url = EXCLUDED.image_url,
    status = EXCLUDED.status,
    category_id = EXCLUDED.category_id,
    updated_at = NOW()
WHERE products.seller_id = EXCLUDED.seller_id OR products.seller_id IN (
    SELECT id FROM users WHERE email IN (
        'seller@technova.shopivo.demo',
        'seller@urbanstyle.shopivo.demo',
        'seller@homenest.shopivo.demo',
        'seller@beautybloom.shopivo.demo',
        'seller@fitzone.shopivo.demo',
        'r210724@rguktrkv.ac.in',
        'seller@securecommerce.dev'
    )
);

-- Product 63/101: Fastrack Casual Analog Black Dial Silicone Watch
INSERT INTO products (
    seller_id,
    category_id,
    name,
    slug,
    description,
    price,
    stock_quantity,
    image_url,
    status,
    created_at,
    updated_at
) VALUES (
    (SELECT id FROM users WHERE email = 'seller@fitzone.shopivo.demo'),
    (SELECT id FROM categories WHERE slug = 'watches'),
    'Fastrack Casual Analog Black Dial Silicone Watch',
    'fastrack-casual-analog-black-silicone-watch',
    'Youthful sporty round watch with bold contrast hands and textured mineral glass. Sweat-resistant grooved silicone strap with sturdy buckle makes it a dependable everyday companion.',
    35.00,
    85,
    '/uploads/products/watches-fastrack-casual-analog.jpg',
    'APPROVED',
    NOW(),
    NOW()
)
ON CONFLICT (slug) DO UPDATE SET
    name = EXCLUDED.name,
    description = EXCLUDED.description,
    price = EXCLUDED.price,
    stock_quantity = EXCLUDED.stock_quantity,
    image_url = EXCLUDED.image_url,
    status = EXCLUDED.status,
    category_id = EXCLUDED.category_id,
    updated_at = NOW()
WHERE products.seller_id = EXCLUDED.seller_id OR products.seller_id IN (
    SELECT id FROM users WHERE email IN (
        'seller@technova.shopivo.demo',
        'seller@urbanstyle.shopivo.demo',
        'seller@homenest.shopivo.demo',
        'seller@beautybloom.shopivo.demo',
        'seller@fitzone.shopivo.demo',
        'r210724@rguktrkv.ac.in',
        'seller@securecommerce.dev'
    )
);

-- Product 64/101: Amazfit Bip 5 Bluetooth Calling Fitness Smartwatch
INSERT INTO products (
    seller_id,
    category_id,
    name,
    slug,
    description,
    price,
    stock_quantity,
    image_url,
    status,
    created_at,
    updated_at
) VALUES (
    (SELECT id FROM users WHERE email = 'seller@technova.shopivo.demo'),
    (SELECT id FROM categories WHERE slug = 'watches'),
    'Amazfit Bip 5 Bluetooth Calling Fitness Smartwatch',
    'amazfit-bip-5-calling-fitness-smartwatch',
    'Ultra-large 1.91-inch color touchscreen display with 4-satellite GPS positioning systems, 120+ sports workout modes, 10-day battery life, and Alexa voice assistant built right in.',
    69.00,
    55,
    '/uploads/products/watches-amazfit-bip-5-smartwatch.jpg',
    'APPROVED',
    NOW(),
    NOW()
)
ON CONFLICT (slug) DO UPDATE SET
    name = EXCLUDED.name,
    description = EXCLUDED.description,
    price = EXCLUDED.price,
    stock_quantity = EXCLUDED.stock_quantity,
    image_url = EXCLUDED.image_url,
    status = EXCLUDED.status,
    category_id = EXCLUDED.category_id,
    updated_at = NOW()
WHERE products.seller_id = EXCLUDED.seller_id OR products.seller_id IN (
    SELECT id FROM users WHERE email IN (
        'seller@technova.shopivo.demo',
        'seller@urbanstyle.shopivo.demo',
        'seller@homenest.shopivo.demo',
        'seller@beautybloom.shopivo.demo',
        'seller@fitzone.shopivo.demo',
        'r210724@rguktrkv.ac.in',
        'seller@securecommerce.dev'
    )
);

-- Product 65/101: Wildcraft 35L Water-Resistant Commuter Laptop Backpack
INSERT INTO products (
    seller_id,
    category_id,
    name,
    slug,
    description,
    price,
    stock_quantity,
    image_url,
    status,
    created_at,
    updated_at
) VALUES (
    (SELECT id FROM users WHERE email = 'seller@fitzone.shopivo.demo'),
    (SELECT id FROM categories WHERE slug = 'bags-accessories'),
    'Wildcraft 35L Water-Resistant Commuter Laptop Backpack',
    'wildcraft-35l-water-resistant-laptop-backpack',
    'Multi-compartment 35-liter backpack crafted with abrasion-resistant polyester and water-repellent coating. Features padded 15.6-inch laptop sleeve and ergonomic airflow back padding.',
    69.00,
    55,
    '/uploads/products/bags-wildcraft-laptop-backpack.jpg',
    'APPROVED',
    NOW(),
    NOW()
)
ON CONFLICT (slug) DO UPDATE SET
    name = EXCLUDED.name,
    description = EXCLUDED.description,
    price = EXCLUDED.price,
    stock_quantity = EXCLUDED.stock_quantity,
    image_url = EXCLUDED.image_url,
    status = EXCLUDED.status,
    category_id = EXCLUDED.category_id,
    updated_at = NOW()
WHERE products.seller_id = EXCLUDED.seller_id OR products.seller_id IN (
    SELECT id FROM users WHERE email IN (
        'seller@technova.shopivo.demo',
        'seller@urbanstyle.shopivo.demo',
        'seller@homenest.shopivo.demo',
        'seller@beautybloom.shopivo.demo',
        'seller@fitzone.shopivo.demo',
        'r210724@rguktrkv.ac.in',
        'seller@securecommerce.dev'
    )
);

-- Product 66/101: Tommy Hilfiger Genuine Leather Bifold Wallet with RFID
INSERT INTO products (
    seller_id,
    category_id,
    name,
    slug,
    description,
    price,
    stock_quantity,
    image_url,
    status,
    created_at,
    updated_at
) VALUES (
    (SELECT id FROM users WHERE email = 'seller@fitzone.shopivo.demo'),
    (SELECT id FROM categories WHERE slug = 'bags-accessories'),
    'Tommy Hilfiger Genuine Leather Bifold Wallet with RFID',
    'tommy-hilfiger-leather-bifold-wallet',
    'Handcrafted 100% cowhide leather billfold wallet with embossed brand stripe. Equipped with RFID-blocking security lining, 6 card slots, 2 hidden slip pockets, and full currency divider.',
    49.00,
    75,
    '/uploads/products/bags-tommy-leather-bifold-wallet.jpg',
    'APPROVED',
    NOW(),
    NOW()
)
ON CONFLICT (slug) DO UPDATE SET
    name = EXCLUDED.name,
    description = EXCLUDED.description,
    price = EXCLUDED.price,
    stock_quantity = EXCLUDED.stock_quantity,
    image_url = EXCLUDED.image_url,
    status = EXCLUDED.status,
    category_id = EXCLUDED.category_id,
    updated_at = NOW()
WHERE products.seller_id = EXCLUDED.seller_id OR products.seller_id IN (
    SELECT id FROM users WHERE email IN (
        'seller@technova.shopivo.demo',
        'seller@urbanstyle.shopivo.demo',
        'seller@homenest.shopivo.demo',
        'seller@beautybloom.shopivo.demo',
        'seller@fitzone.shopivo.demo',
        'r210724@rguktrkv.ac.in',
        'seller@securecommerce.dev'
    )
);

-- Product 67/101: Lavie Women's Structured Faux Leather Tote Handbag
INSERT INTO products (
    seller_id,
    category_id,
    name,
    slug,
    description,
    price,
    stock_quantity,
    image_url,
    status,
    created_at,
    updated_at
) VALUES (
    (SELECT id FROM users WHERE email = 'seller@urbanstyle.shopivo.demo'),
    (SELECT id FROM categories WHERE slug = 'bags-accessories'),
    'Lavie Women''s Structured Faux Leather Tote Handbag',
    'lavie-womens-structured-leather-tote',
    'Spacious shoulder tote with dual top carry handles and detachable adjustable crossbody strap. Premium saffiano textured PU leather with gold-tone hardware and central zippered divider.',
    65.00,
    50,
    '/uploads/products/bags-lavie-womens-tote-handbag.jpg',
    'APPROVED',
    NOW(),
    NOW()
)
ON CONFLICT (slug) DO UPDATE SET
    name = EXCLUDED.name,
    description = EXCLUDED.description,
    price = EXCLUDED.price,
    stock_quantity = EXCLUDED.stock_quantity,
    image_url = EXCLUDED.image_url,
    status = EXCLUDED.status,
    category_id = EXCLUDED.category_id,
    updated_at = NOW()
WHERE products.seller_id = EXCLUDED.seller_id OR products.seller_id IN (
    SELECT id FROM users WHERE email IN (
        'seller@technova.shopivo.demo',
        'seller@urbanstyle.shopivo.demo',
        'seller@homenest.shopivo.demo',
        'seller@beautybloom.shopivo.demo',
        'seller@fitzone.shopivo.demo',
        'r210724@rguktrkv.ac.in',
        'seller@securecommerce.dev'
    )
);

-- Product 68/101: Ray-Ban Aviator Classic Polarized Sunglasses RB3025
INSERT INTO products (
    seller_id,
    category_id,
    name,
    slug,
    description,
    price,
    stock_quantity,
    image_url,
    status,
    created_at,
    updated_at
) VALUES (
    (SELECT id FROM users WHERE email = 'seller@fitzone.shopivo.demo'),
    (SELECT id FROM categories WHERE slug = 'bags-accessories'),
    'Ray-Ban Aviator Classic Polarized Sunglasses RB3025',
    'ray-ban-aviator-classic-sunglasses',
    'The timeless teardrop pilot sunglasses featuring durable gold metal wire frame, crystal green polarized lenses offering 100% UV400 protection, and clear adjustable silicone nose pads.',
    89.00,
    40,
    '/uploads/products/bags-rayban-aviator-sunglasses.jpg',
    'APPROVED',
    NOW(),
    NOW()
)
ON CONFLICT (slug) DO UPDATE SET
    name = EXCLUDED.name,
    description = EXCLUDED.description,
    price = EXCLUDED.price,
    stock_quantity = EXCLUDED.stock_quantity,
    image_url = EXCLUDED.image_url,
    status = EXCLUDED.status,
    category_id = EXCLUDED.category_id,
    updated_at = NOW()
WHERE products.seller_id = EXCLUDED.seller_id OR products.seller_id IN (
    SELECT id FROM users WHERE email IN (
        'seller@technova.shopivo.demo',
        'seller@urbanstyle.shopivo.demo',
        'seller@homenest.shopivo.demo',
        'seller@beautybloom.shopivo.demo',
        'seller@fitzone.shopivo.demo',
        'r210724@rguktrkv.ac.in',
        'seller@securecommerce.dev'
    )
);

-- Product 69/101: Safari 45L Duffel Bag with Dedicated Shoe Pocket
INSERT INTO products (
    seller_id,
    category_id,
    name,
    slug,
    description,
    price,
    stock_quantity,
    image_url,
    status,
    created_at,
    updated_at
) VALUES (
    (SELECT id FROM users WHERE email = 'seller@fitzone.shopivo.demo'),
    (SELECT id FROM categories WHERE slug = 'bags-accessories'),
    'Safari 45L Duffel Bag with Dedicated Shoe Pocket',
    'safari-45l-gym-duffel-shoe-pocket',
    'Lightweight tear-resistant nylon sports duffel bag with water-resistant bottom. Includes ventilated side zip shoe compartment, wet towel pouch, and detachable padded shoulder strap.',
    55.00,
    60,
    '/uploads/products/bags-safari-gym-duffel-shoe-pocket.jpg',
    'APPROVED',
    NOW(),
    NOW()
)
ON CONFLICT (slug) DO UPDATE SET
    name = EXCLUDED.name,
    description = EXCLUDED.description,
    price = EXCLUDED.price,
    stock_quantity = EXCLUDED.stock_quantity,
    image_url = EXCLUDED.image_url,
    status = EXCLUDED.status,
    category_id = EXCLUDED.category_id,
    updated_at = NOW()
WHERE products.seller_id = EXCLUDED.seller_id OR products.seller_id IN (
    SELECT id FROM users WHERE email IN (
        'seller@technova.shopivo.demo',
        'seller@urbanstyle.shopivo.demo',
        'seller@homenest.shopivo.demo',
        'seller@beautybloom.shopivo.demo',
        'seller@fitzone.shopivo.demo',
        'r210724@rguktrkv.ac.in',
        'seller@securecommerce.dev'
    )
);

-- Product 70/101: Spigen Minimalist Carbon Fiber Slim RFID Cardholder
INSERT INTO products (
    seller_id,
    category_id,
    name,
    slug,
    description,
    price,
    stock_quantity,
    image_url,
    status,
    created_at,
    updated_at
) VALUES (
    (SELECT id FROM users WHERE email = 'seller@fitzone.shopivo.demo'),
    (SELECT id FROM categories WHERE slug = 'bags-accessories'),
    'Spigen Minimalist Carbon Fiber Slim RFID Cardholder',
    'spigen-carbon-fiber-slim-rfid-cardholder',
    'Aviation-grade aluminum chassis wrapped in sleek woven carbon fiber plates. Elastic expandable webbing holds up to 12 cards without stretching, plus an integrated spring money clip.',
    35.00,
    85,
    '/uploads/products/bags-spigen-carbon-fiber-cardholder.jpg',
    'APPROVED',
    NOW(),
    NOW()
)
ON CONFLICT (slug) DO UPDATE SET
    name = EXCLUDED.name,
    description = EXCLUDED.description,
    price = EXCLUDED.price,
    stock_quantity = EXCLUDED.stock_quantity,
    image_url = EXCLUDED.image_url,
    status = EXCLUDED.status,
    category_id = EXCLUDED.category_id,
    updated_at = NOW()
WHERE products.seller_id = EXCLUDED.seller_id OR products.seller_id IN (
    SELECT id FROM users WHERE email IN (
        'seller@technova.shopivo.demo',
        'seller@urbanstyle.shopivo.demo',
        'seller@homenest.shopivo.demo',
        'seller@beautybloom.shopivo.demo',
        'seller@fitzone.shopivo.demo',
        'r210724@rguktrkv.ac.in',
        'seller@securecommerce.dev'
    )
);

-- Product 71/101: Caprese Floral Print Zip-Around Travel Vanity Pouch
INSERT INTO products (
    seller_id,
    category_id,
    name,
    slug,
    description,
    price,
    stock_quantity,
    image_url,
    status,
    created_at,
    updated_at
) VALUES (
    (SELECT id FROM users WHERE email = 'seller@urbanstyle.shopivo.demo'),
    (SELECT id FROM categories WHERE slug = 'bags-accessories'),
    'Caprese Floral Print Zip-Around Travel Vanity Pouch',
    'caprese-floral-travel-vanity-pouch',
    'Chic cosmetic organizer bag with waterproof wipe-clean lining, wide U-zip opening, interior brush elastic slots, and mesh accessory pocket. Perfect for toiletries and travel essentials.',
    29.00,
    90,
    '/uploads/products/bags-caprese-floral-vanity-pouch.jpg',
    'APPROVED',
    NOW(),
    NOW()
)
ON CONFLICT (slug) DO UPDATE SET
    name = EXCLUDED.name,
    description = EXCLUDED.description,
    price = EXCLUDED.price,
    stock_quantity = EXCLUDED.stock_quantity,
    image_url = EXCLUDED.image_url,
    status = EXCLUDED.status,
    category_id = EXCLUDED.category_id,
    updated_at = NOW()
WHERE products.seller_id = EXCLUDED.seller_id OR products.seller_id IN (
    SELECT id FROM users WHERE email IN (
        'seller@technova.shopivo.demo',
        'seller@urbanstyle.shopivo.demo',
        'seller@homenest.shopivo.demo',
        'seller@beautybloom.shopivo.demo',
        'seller@fitzone.shopivo.demo',
        'r210724@rguktrkv.ac.in',
        'seller@securecommerce.dev'
    )
);

-- Product 72/101: Titan Stunner Matte Black Metal Buckle Reversible Leather Belt
INSERT INTO products (
    seller_id,
    category_id,
    name,
    slug,
    description,
    price,
    stock_quantity,
    image_url,
    status,
    created_at,
    updated_at
) VALUES (
    (SELECT id FROM users WHERE email = 'seller@fitzone.shopivo.demo'),
    (SELECT id FROM categories WHERE slug = 'bags-accessories'),
    'Titan Stunner Matte Black Metal Buckle Reversible Leather Belt',
    'titan-stunner-reversible-leather-belt',
    '100% full-grain leather dress belt with a twistable swivel buckle mechanism for quick switching between formal black and casual rich brown. 35mm width with feather-edged stitching.',
    45.00,
    70,
    '/uploads/products/bags-titan-reversible-leather-belt.jpg',
    'APPROVED',
    NOW(),
    NOW()
)
ON CONFLICT (slug) DO UPDATE SET
    name = EXCLUDED.name,
    description = EXCLUDED.description,
    price = EXCLUDED.price,
    stock_quantity = EXCLUDED.stock_quantity,
    image_url = EXCLUDED.image_url,
    status = EXCLUDED.status,
    category_id = EXCLUDED.category_id,
    updated_at = NOW()
WHERE products.seller_id = EXCLUDED.seller_id OR products.seller_id IN (
    SELECT id FROM users WHERE email IN (
        'seller@technova.shopivo.demo',
        'seller@urbanstyle.shopivo.demo',
        'seller@homenest.shopivo.demo',
        'seller@beautybloom.shopivo.demo',
        'seller@fitzone.shopivo.demo',
        'r210724@rguktrkv.ac.in',
        'seller@securecommerce.dev'
    )
);

-- Product 73/101: Spigen Ultra Hybrid Clear Case for iPhone 15 & 16
INSERT INTO products (
    seller_id,
    category_id,
    name,
    slug,
    description,
    price,
    stock_quantity,
    image_url,
    status,
    created_at,
    updated_at
) VALUES (
    (SELECT id FROM users WHERE email = 'seller@technova.shopivo.demo'),
    (SELECT id FROM categories WHERE slug = 'mobile-accessories'),
    'Spigen Ultra Hybrid Clear Case for iPhone 15 & 16',
    'spigen-ultra-hybrid-clear-case',
    'Crystal-clear anti-yellowing polycarbonate back with shock-absorbing TPU bumper. Raised bezels protect screen and camera lens, while Air Cushion technology disperses drops.',
    39.00,
    90,
    '/uploads/products/mobile-spigen-ultra-hybrid-case.jpg',
    'APPROVED',
    NOW(),
    NOW()
)
ON CONFLICT (slug) DO UPDATE SET
    name = EXCLUDED.name,
    description = EXCLUDED.description,
    price = EXCLUDED.price,
    stock_quantity = EXCLUDED.stock_quantity,
    image_url = EXCLUDED.image_url,
    status = EXCLUDED.status,
    category_id = EXCLUDED.category_id,
    updated_at = NOW()
WHERE products.seller_id = EXCLUDED.seller_id OR products.seller_id IN (
    SELECT id FROM users WHERE email IN (
        'seller@technova.shopivo.demo',
        'seller@urbanstyle.shopivo.demo',
        'seller@homenest.shopivo.demo',
        'seller@beautybloom.shopivo.demo',
        'seller@fitzone.shopivo.demo',
        'r210724@rguktrkv.ac.in',
        'seller@securecommerce.dev'
    )
);

-- Product 74/101: Boat 65W GaN Dual USB-C & USB-A Fast Wall Charger
INSERT INTO products (
    seller_id,
    category_id,
    name,
    slug,
    description,
    price,
    stock_quantity,
    image_url,
    status,
    created_at,
    updated_at
) VALUES (
    (SELECT id FROM users WHERE email = 'seller@technova.shopivo.demo'),
    (SELECT id FROM categories WHERE slug = 'mobile-accessories'),
    'Boat 65W GaN Dual USB-C & USB-A Fast Wall Charger',
    'boat-65w-gan-dual-fast-wall-charger',
    'Next-generation Gallium Nitride power adapter providing PD 3.0 and QC 4.0 fast charging. Safely powers MacBooks, iPads, Galaxy devices, and iPhones with intelligent temperature control.',
    59.00,
    75,
    '/uploads/products/mobile-boat-65w-gan-wall-charger.jpg',
    'APPROVED',
    NOW(),
    NOW()
)
ON CONFLICT (slug) DO UPDATE SET
    name = EXCLUDED.name,
    description = EXCLUDED.description,
    price = EXCLUDED.price,
    stock_quantity = EXCLUDED.stock_quantity,
    image_url = EXCLUDED.image_url,
    status = EXCLUDED.status,
    category_id = EXCLUDED.category_id,
    updated_at = NOW()
WHERE products.seller_id = EXCLUDED.seller_id OR products.seller_id IN (
    SELECT id FROM users WHERE email IN (
        'seller@technova.shopivo.demo',
        'seller@urbanstyle.shopivo.demo',
        'seller@homenest.shopivo.demo',
        'seller@beautybloom.shopivo.demo',
        'seller@fitzone.shopivo.demo',
        'r210724@rguktrkv.ac.in',
        'seller@securecommerce.dev'
    )
);

-- Product 75/101: Portronics Braided 60W USB-C to USB-C Fast Cable 2m
INSERT INTO products (
    seller_id,
    category_id,
    name,
    slug,
    description,
    price,
    stock_quantity,
    image_url,
    status,
    created_at,
    updated_at
) VALUES (
    (SELECT id FROM users WHERE email = 'seller@technova.shopivo.demo'),
    (SELECT id FROM categories WHERE slug = 'mobile-accessories'),
    'Portronics Braided 60W USB-C to USB-C Fast Cable 2m',
    'portronics-braided-60w-usb-c-cable-2m',
    'Heavy-duty nylon braided cable tested to survive 20,000+ bends. Supports 60W Power Delivery rapid charging and high-speed 480 Mbps data sync with laser-welded aluminum alloy connectors.',
    19.00,
    100,
    '/uploads/products/mobile-portronics-braided-usbc-cable.jpg',
    'APPROVED',
    NOW(),
    NOW()
)
ON CONFLICT (slug) DO UPDATE SET
    name = EXCLUDED.name,
    description = EXCLUDED.description,
    price = EXCLUDED.price,
    stock_quantity = EXCLUDED.stock_quantity,
    image_url = EXCLUDED.image_url,
    status = EXCLUDED.status,
    category_id = EXCLUDED.category_id,
    updated_at = NOW()
WHERE products.seller_id = EXCLUDED.seller_id OR products.seller_id IN (
    SELECT id FROM users WHERE email IN (
        'seller@technova.shopivo.demo',
        'seller@urbanstyle.shopivo.demo',
        'seller@homenest.shopivo.demo',
        'seller@beautybloom.shopivo.demo',
        'seller@fitzone.shopivo.demo',
        'r210724@rguktrkv.ac.in',
        'seller@securecommerce.dev'
    )
);

-- Product 76/101: Amkette Magnetic Dashboard & Windshield Car Phone Mount
INSERT INTO products (
    seller_id,
    category_id,
    name,
    slug,
    description,
    price,
    stock_quantity,
    image_url,
    status,
    created_at,
    updated_at
) VALUES (
    (SELECT id FROM users WHERE email = 'seller@technova.shopivo.demo'),
    (SELECT id FROM categories WHERE slug = 'mobile-accessories'),
    'Amkette Magnetic Dashboard & Windshield Car Phone Mount',
    'amkette-magnetic-dashboard-car-mount',
    'Super-strong neodymium N52 rare-earth magnets hold phones firmly across potholes and sudden turns. Sticky suction gel pad attaches firmly to car dashboard or windshield with 360-degree ball joint.',
    29.00,
    80,
    '/uploads/products/mobile-amkette-magnetic-car-mount.jpg',
    'APPROVED',
    NOW(),
    NOW()
)
ON CONFLICT (slug) DO UPDATE SET
    name = EXCLUDED.name,
    description = EXCLUDED.description,
    price = EXCLUDED.price,
    stock_quantity = EXCLUDED.stock_quantity,
    image_url = EXCLUDED.image_url,
    status = EXCLUDED.status,
    category_id = EXCLUDED.category_id,
    updated_at = NOW()
WHERE products.seller_id = EXCLUDED.seller_id OR products.seller_id IN (
    SELECT id FROM users WHERE email IN (
        'seller@technova.shopivo.demo',
        'seller@urbanstyle.shopivo.demo',
        'seller@homenest.shopivo.demo',
        'seller@beautybloom.shopivo.demo',
        'seller@fitzone.shopivo.demo',
        'r210724@rguktrkv.ac.in',
        'seller@securecommerce.dev'
    )
);

-- Product 77/101: Mi 10000mAh Pocket Power Bank 3i with 22.5W Fast Charge
INSERT INTO products (
    seller_id,
    category_id,
    name,
    slug,
    description,
    price,
    stock_quantity,
    image_url,
    status,
    created_at,
    updated_at
) VALUES (
    (SELECT id FROM users WHERE email = 'seller@technova.shopivo.demo'),
    (SELECT id FROM categories WHERE slug = 'mobile-accessories'),
    'Mi 10000mAh Pocket Power Bank 3i with 22.5W Fast Charge',
    'mi-10000mah-pocket-power-bank-3i',
    'Compact lithium polymer portable battery pack with dual input and triple output ports. Features 22.5W two-way fast charging, aluminum alloy casing, and 12-layer advanced circuit protection.',
    69.00,
    60,
    '/uploads/products/mobile-mi-10000mah-power-bank.jpg',
    'APPROVED',
    NOW(),
    NOW()
)
ON CONFLICT (slug) DO UPDATE SET
    name = EXCLUDED.name,
    description = EXCLUDED.description,
    price = EXCLUDED.price,
    stock_quantity = EXCLUDED.stock_quantity,
    image_url = EXCLUDED.image_url,
    status = EXCLUDED.status,
    category_id = EXCLUDED.category_id,
    updated_at = NOW()
WHERE products.seller_id = EXCLUDED.seller_id OR products.seller_id IN (
    SELECT id FROM users WHERE email IN (
        'seller@technova.shopivo.demo',
        'seller@urbanstyle.shopivo.demo',
        'seller@homenest.shopivo.demo',
        'seller@beautybloom.shopivo.demo',
        'seller@fitzone.shopivo.demo',
        'r210724@rguktrkv.ac.in',
        'seller@securecommerce.dev'
    )
);

-- Product 78/101: OpenSecret 9H Edge-to-Edge Tempered Glass Screen Protector
INSERT INTO products (
    seller_id,
    category_id,
    name,
    slug,
    description,
    price,
    stock_quantity,
    image_url,
    status,
    created_at,
    updated_at
) VALUES (
    (SELECT id FROM users WHERE email = 'seller@technova.shopivo.demo'),
    (SELECT id FROM categories WHERE slug = 'mobile-accessories'),
    'OpenSecret 9H Edge-to-Edge Tempered Glass Screen Protector',
    'opensecret-9h-tempered-glass-protector',
    'Military-grade shatterproof 9H tempered glass with oleophobic anti-fingerprint coating. 0.33mm ultra-thin high-transparency glass ensures 100% touch sensitivity and crystal-clear display.',
    19.00,
    100,
    '/uploads/products/mobile-9h-tempered-glass-screen.jpg',
    'APPROVED',
    NOW(),
    NOW()
)
ON CONFLICT (slug) DO UPDATE SET
    name = EXCLUDED.name,
    description = EXCLUDED.description,
    price = EXCLUDED.price,
    stock_quantity = EXCLUDED.stock_quantity,
    image_url = EXCLUDED.image_url,
    status = EXCLUDED.status,
    category_id = EXCLUDED.category_id,
    updated_at = NOW()
WHERE products.seller_id = EXCLUDED.seller_id OR products.seller_id IN (
    SELECT id FROM users WHERE email IN (
        'seller@technova.shopivo.demo',
        'seller@urbanstyle.shopivo.demo',
        'seller@homenest.shopivo.demo',
        'seller@beautybloom.shopivo.demo',
        'seller@fitzone.shopivo.demo',
        'r210724@rguktrkv.ac.in',
        'seller@securecommerce.dev'
    )
);

-- Product 79/101: Boult Audio ProBass Curve Neckband Bluetooth Earphones
INSERT INTO products (
    seller_id,
    category_id,
    name,
    slug,
    description,
    price,
    stock_quantity,
    image_url,
    status,
    created_at,
    updated_at
) VALUES (
    (SELECT id FROM users WHERE email = 'seller@technova.shopivo.demo'),
    (SELECT id FROM categories WHERE slug = 'mobile-accessories'),
    'Boult Audio ProBass Curve Neckband Bluetooth Earphones',
    'boult-audio-probass-curve-neckband',
    'Flexible magnetic neckband earphones offering 30 hours of continuous playback and fast charging. Environmental Noise Cancellation mic and IPX5 sweat resistance for fitness workouts.',
    49.00,
    70,
    '/uploads/products/mobile-boult-probass-curve-neckband.jpg',
    'APPROVED',
    NOW(),
    NOW()
)
ON CONFLICT (slug) DO UPDATE SET
    name = EXCLUDED.name,
    description = EXCLUDED.description,
    price = EXCLUDED.price,
    stock_quantity = EXCLUDED.stock_quantity,
    image_url = EXCLUDED.image_url,
    status = EXCLUDED.status,
    category_id = EXCLUDED.category_id,
    updated_at = NOW()
WHERE products.seller_id = EXCLUDED.seller_id OR products.seller_id IN (
    SELECT id FROM users WHERE email IN (
        'seller@technova.shopivo.demo',
        'seller@urbanstyle.shopivo.demo',
        'seller@homenest.shopivo.demo',
        'seller@beautybloom.shopivo.demo',
        'seller@fitzone.shopivo.demo',
        'r210724@rguktrkv.ac.in',
        'seller@securecommerce.dev'
    )
);

-- Product 80/101: Minimalist Ceramic Ribbed Flower Vase — Matte Off-White
INSERT INTO products (
    seller_id,
    category_id,
    name,
    slug,
    description,
    price,
    stock_quantity,
    image_url,
    status,
    created_at,
    updated_at
) VALUES (
    (SELECT id FROM users WHERE email = 'seller@homenest.shopivo.demo'),
    (SELECT id FROM categories WHERE slug = 'home-decor'),
    'Minimalist Ceramic Ribbed Flower Vase — Matte Off-White',
    'minimalist-ceramic-ribbed-flower-vase',
    'Nordic artisan handcrafted ceramic vase with tactile vertical ribbed detailing and matte unglazed stoneware texture. 20cm height perfect for dried pampas grass, fresh tulips, and dining tables.',
    39.00,
    60,
    '/uploads/products/decor-ceramic-ribbed-flower-vase.jpg',
    'APPROVED',
    NOW(),
    NOW()
)
ON CONFLICT (slug) DO UPDATE SET
    name = EXCLUDED.name,
    description = EXCLUDED.description,
    price = EXCLUDED.price,
    stock_quantity = EXCLUDED.stock_quantity,
    image_url = EXCLUDED.image_url,
    status = EXCLUDED.status,
    category_id = EXCLUDED.category_id,
    updated_at = NOW()
WHERE products.seller_id = EXCLUDED.seller_id OR products.seller_id IN (
    SELECT id FROM users WHERE email IN (
        'seller@technova.shopivo.demo',
        'seller@urbanstyle.shopivo.demo',
        'seller@homenest.shopivo.demo',
        'seller@beautybloom.shopivo.demo',
        'seller@fitzone.shopivo.demo',
        'r210724@rguktrkv.ac.in',
        'seller@securecommerce.dev'
    )
);

-- Product 81/101: Aromatherapy Natural Soy Wax Scented Candle in Amber Glass
INSERT INTO products (
    seller_id,
    category_id,
    name,
    slug,
    description,
    price,
    stock_quantity,
    image_url,
    status,
    created_at,
    updated_at
) VALUES (
    (SELECT id FROM users WHERE email = 'seller@homenest.shopivo.demo'),
    (SELECT id FROM categories WHERE slug = 'home-decor'),
    'Aromatherapy Natural Soy Wax Scented Candle in Amber Glass',
    'aromatherapy-natural-soy-scented-candle',
    'Hand-poured 100% natural soy wax candle scented with calming lavender, French vanilla, and sandalwood essential oils. Cotton lead-free wick burns cleanly for up to 45 relaxing hours.',
    29.00,
    85,
    '/uploads/products/decor-aromatherapy-soy-scented-candle.jpg',
    'APPROVED',
    NOW(),
    NOW()
)
ON CONFLICT (slug) DO UPDATE SET
    name = EXCLUDED.name,
    description = EXCLUDED.description,
    price = EXCLUDED.price,
    stock_quantity = EXCLUDED.stock_quantity,
    image_url = EXCLUDED.image_url,
    status = EXCLUDED.status,
    category_id = EXCLUDED.category_id,
    updated_at = NOW()
WHERE products.seller_id = EXCLUDED.seller_id OR products.seller_id IN (
    SELECT id FROM users WHERE email IN (
        'seller@technova.shopivo.demo',
        'seller@urbanstyle.shopivo.demo',
        'seller@homenest.shopivo.demo',
        'seller@beautybloom.shopivo.demo',
        'seller@fitzone.shopivo.demo',
        'r210724@rguktrkv.ac.in',
        'seller@securecommerce.dev'
    )
);

-- Product 82/101: Warm White 10M LED Copper Wire Fairy String Lights
INSERT INTO products (
    seller_id,
    category_id,
    name,
    slug,
    description,
    price,
    stock_quantity,
    image_url,
    status,
    created_at,
    updated_at
) VALUES (
    (SELECT id FROM users WHERE email = 'seller@homenest.shopivo.demo'),
    (SELECT id FROM categories WHERE slug = 'home-decor'),
    'Warm White 10M LED Copper Wire Fairy String Lights',
    'warm-white-10m-fairy-string-lights',
    '100 micro LED warm ambient starry lights along flexible bendable copper wire. USB-powered with low voltage heat-safe operation, ideal for bedroom headboards, indoor plants, and cozy photo walls.',
    19.00,
    100,
    '/uploads/products/decor-warm-white-fairy-string-lights.jpg',
    'APPROVED',
    NOW(),
    NOW()
)
ON CONFLICT (slug) DO UPDATE SET
    name = EXCLUDED.name,
    description = EXCLUDED.description,
    price = EXCLUDED.price,
    stock_quantity = EXCLUDED.stock_quantity,
    image_url = EXCLUDED.image_url,
    status = EXCLUDED.status,
    category_id = EXCLUDED.category_id,
    updated_at = NOW()
WHERE products.seller_id = EXCLUDED.seller_id OR products.seller_id IN (
    SELECT id FROM users WHERE email IN (
        'seller@technova.shopivo.demo',
        'seller@urbanstyle.shopivo.demo',
        'seller@homenest.shopivo.demo',
        'seller@beautybloom.shopivo.demo',
        'seller@fitzone.shopivo.demo',
        'r210724@rguktrkv.ac.in',
        'seller@securecommerce.dev'
    )
);

-- Product 83/101: Macrame Boho Wall Hanging Tapestry with Driftwood Rod
INSERT INTO products (
    seller_id,
    category_id,
    name,
    slug,
    description,
    price,
    stock_quantity,
    image_url,
    status,
    created_at,
    updated_at
) VALUES (
    (SELECT id FROM users WHERE email = 'seller@homenest.shopivo.demo'),
    (SELECT id FROM categories WHERE slug = 'home-decor'),
    'Macrame Boho Wall Hanging Tapestry with Driftwood Rod',
    'macrame-boho-wall-hanging-tapestry',
    'Intricately woven geometric bohemian macrame tapestry made from 100% unbleached natural cotton rope. Mounted on a polished natural wooden dowel to add cozy warmth and texture to living spaces.',
    45.00,
    50,
    '/uploads/products/decor-macrame-boho-wall-hanging.jpg',
    'APPROVED',
    NOW(),
    NOW()
)
ON CONFLICT (slug) DO UPDATE SET
    name = EXCLUDED.name,
    description = EXCLUDED.description,
    price = EXCLUDED.price,
    stock_quantity = EXCLUDED.stock_quantity,
    image_url = EXCLUDED.image_url,
    status = EXCLUDED.status,
    category_id = EXCLUDED.category_id,
    updated_at = NOW()
WHERE products.seller_id = EXCLUDED.seller_id OR products.seller_id IN (
    SELECT id FROM users WHERE email IN (
        'seller@technova.shopivo.demo',
        'seller@urbanstyle.shopivo.demo',
        'seller@homenest.shopivo.demo',
        'seller@beautybloom.shopivo.demo',
        'seller@fitzone.shopivo.demo',
        'r210724@rguktrkv.ac.in',
        'seller@securecommerce.dev'
    )
);

-- Product 84/101: Set of 3 Framed Botanical Canvas Wall Art Prints
INSERT INTO products (
    seller_id,
    category_id,
    name,
    slug,
    description,
    price,
    stock_quantity,
    image_url,
    status,
    created_at,
    updated_at
) VALUES (
    (SELECT id FROM users WHERE email = 'seller@homenest.shopivo.demo'),
    (SELECT id FROM categories WHERE slug = 'home-decor'),
    'Set of 3 Framed Botanical Canvas Wall Art Prints',
    'set-of-3-botanical-canvas-wall-art',
    'Trio of minimalist botanical line-art canvas prints in Scandinavian neutral tones. Pre-framed in sturdy black composite frames with shatterproof acrylic glass, ready to hang with included brackets.',
    59.00,
    45,
    '/uploads/products/decor-botanical-canvas-wall-art.jpg',
    'APPROVED',
    NOW(),
    NOW()
)
ON CONFLICT (slug) DO UPDATE SET
    name = EXCLUDED.name,
    description = EXCLUDED.description,
    price = EXCLUDED.price,
    stock_quantity = EXCLUDED.stock_quantity,
    image_url = EXCLUDED.image_url,
    status = EXCLUDED.status,
    category_id = EXCLUDED.category_id,
    updated_at = NOW()
WHERE products.seller_id = EXCLUDED.seller_id OR products.seller_id IN (
    SELECT id FROM users WHERE email IN (
        'seller@technova.shopivo.demo',
        'seller@urbanstyle.shopivo.demo',
        'seller@homenest.shopivo.demo',
        'seller@beautybloom.shopivo.demo',
        'seller@fitzone.shopivo.demo',
        'r210724@rguktrkv.ac.in',
        'seller@securecommerce.dev'
    )
);

-- Product 85/101: Moroccan Handcrafted Glass & Metal Tea-Light Lantern
INSERT INTO products (
    seller_id,
    category_id,
    name,
    slug,
    description,
    price,
    stock_quantity,
    image_url,
    status,
    created_at,
    updated_at
) VALUES (
    (SELECT id FROM users WHERE email = 'seller@homenest.shopivo.demo'),
    (SELECT id FROM categories WHERE slug = 'home-decor'),
    'Moroccan Handcrafted Glass & Metal Tea-Light Lantern',
    'moroccan-handcrafted-glass-tea-light-lantern',
    'Vintage antique brass filigree lantern featuring stained amber and sapphire glass side panels. Casts enchanting decorative shadow patterns across patios, balconies, and festive dinner tables.',
    35.00,
    65,
    '/uploads/products/decor-moroccan-glass-lantern.jpg',
    'APPROVED',
    NOW(),
    NOW()
)
ON CONFLICT (slug) DO UPDATE SET
    name = EXCLUDED.name,
    description = EXCLUDED.description,
    price = EXCLUDED.price,
    stock_quantity = EXCLUDED.stock_quantity,
    image_url = EXCLUDED.image_url,
    status = EXCLUDED.status,
    category_id = EXCLUDED.category_id,
    updated_at = NOW()
WHERE products.seller_id = EXCLUDED.seller_id OR products.seller_id IN (
    SELECT id FROM users WHERE email IN (
        'seller@technova.shopivo.demo',
        'seller@urbanstyle.shopivo.demo',
        'seller@homenest.shopivo.demo',
        'seller@beautybloom.shopivo.demo',
        'seller@fitzone.shopivo.demo',
        'r210724@rguktrkv.ac.in',
        'seller@securecommerce.dev'
    )
);

-- Product 86/101: Modern Velvet Cushion Covers Set of 4 — Emerald Forest
INSERT INTO products (
    seller_id,
    category_id,
    name,
    slug,
    description,
    price,
    stock_quantity,
    image_url,
    status,
    created_at,
    updated_at
) VALUES (
    (SELECT id FROM users WHERE email = 'seller@homenest.shopivo.demo'),
    (SELECT id FROM categories WHERE slug = 'home-decor'),
    'Modern Velvet Cushion Covers Set of 4 — Emerald Forest',
    'modern-velvet-cushion-covers-set-4',
    'Set of four 16x16 inch plush Dutch velvet throw pillow covers in deep CodeChatura-inspired emerald green. Features concealed color-matched zippers and machine washable fade-resistant fabric.',
    49.00,
    55,
    '/uploads/products/decor-velvet-cushion-covers-emerald.jpg',
    'APPROVED',
    NOW(),
    NOW()
)
ON CONFLICT (slug) DO UPDATE SET
    name = EXCLUDED.name,
    description = EXCLUDED.description,
    price = EXCLUDED.price,
    stock_quantity = EXCLUDED.stock_quantity,
    image_url = EXCLUDED.image_url,
    status = EXCLUDED.status,
    category_id = EXCLUDED.category_id,
    updated_at = NOW()
WHERE products.seller_id = EXCLUDED.seller_id OR products.seller_id IN (
    SELECT id FROM users WHERE email IN (
        'seller@technova.shopivo.demo',
        'seller@urbanstyle.shopivo.demo',
        'seller@homenest.shopivo.demo',
        'seller@beautybloom.shopivo.demo',
        'seller@fitzone.shopivo.demo',
        'r210724@rguktrkv.ac.in',
        'seller@securecommerce.dev'
    )
);

-- Product 87/101: Monopoly Deluxe Edition Board Game with Metal Tokens
INSERT INTO products (
    seller_id,
    category_id,
    name,
    slug,
    description,
    price,
    stock_quantity,
    image_url,
    status,
    created_at,
    updated_at
) VALUES (
    (SELECT id FROM users WHERE email = 'seller@fitzone.shopivo.demo'),
    (SELECT id FROM categories WHERE slug = 'toys-games'),
    'Monopoly Deluxe Edition Board Game with Metal Tokens',
    'monopoly-deluxe-edition-board-game',
    'The world''s favorite family board game featuring premium wooden houses and hotels, heavyweight die-cast player tokens, gold foil title deed cards, and a nostalgic folding game board.',
    59.00,
    50,
    '/uploads/products/toys-monopoly-deluxe-board-game.jpg',
    'APPROVED',
    NOW(),
    NOW()
)
ON CONFLICT (slug) DO UPDATE SET
    name = EXCLUDED.name,
    description = EXCLUDED.description,
    price = EXCLUDED.price,
    stock_quantity = EXCLUDED.stock_quantity,
    image_url = EXCLUDED.image_url,
    status = EXCLUDED.status,
    category_id = EXCLUDED.category_id,
    updated_at = NOW()
WHERE products.seller_id = EXCLUDED.seller_id OR products.seller_id IN (
    SELECT id FROM users WHERE email IN (
        'seller@technova.shopivo.demo',
        'seller@urbanstyle.shopivo.demo',
        'seller@homenest.shopivo.demo',
        'seller@beautybloom.shopivo.demo',
        'seller@fitzone.shopivo.demo',
        'r210724@rguktrkv.ac.in',
        'seller@securecommerce.dev'
    )
);

-- Product 88/101: Rubik's Speed Cube 3x3 Magnetic Stickerless
INSERT INTO products (
    seller_id,
    category_id,
    name,
    slug,
    description,
    price,
    stock_quantity,
    image_url,
    status,
    created_at,
    updated_at
) VALUES (
    (SELECT id FROM users WHERE email = 'seller@fitzone.shopivo.demo'),
    (SELECT id FROM categories WHERE slug = 'toys-games'),
    'Rubik''s Speed Cube 3x3 Magnetic Stickerless',
    'rubiks-speed-cube-3x3-magnetic',
    'Competition-ready 3x3 speed cube equipped with 48 factory-installed positioning magnets, anti-pop mechanism, adjustable spring tensioning, and frosted scratch-resistant bright plastic surfaces.',
    25.00,
    95,
    '/uploads/products/toys-rubiks-speed-cube-3x3.jpg',
    'APPROVED',
    NOW(),
    NOW()
)
ON CONFLICT (slug) DO UPDATE SET
    name = EXCLUDED.name,
    description = EXCLUDED.description,
    price = EXCLUDED.price,
    stock_quantity = EXCLUDED.stock_quantity,
    image_url = EXCLUDED.image_url,
    status = EXCLUDED.status,
    category_id = EXCLUDED.category_id,
    updated_at = NOW()
WHERE products.seller_id = EXCLUDED.seller_id OR products.seller_id IN (
    SELECT id FROM users WHERE email IN (
        'seller@technova.shopivo.demo',
        'seller@urbanstyle.shopivo.demo',
        'seller@homenest.shopivo.demo',
        'seller@beautybloom.shopivo.demo',
        'seller@fitzone.shopivo.demo',
        'r210724@rguktrkv.ac.in',
        'seller@securecommerce.dev'
    )
);

-- Product 89/101: Magnetic 60-Piece 3D STEM Building Tiles Set
INSERT INTO products (
    seller_id,
    category_id,
    name,
    slug,
    description,
    price,
    stock_quantity,
    image_url,
    status,
    created_at,
    updated_at
) VALUES (
    (SELECT id FROM users WHERE email = 'seller@fitzone.shopivo.demo'),
    (SELECT id FROM categories WHERE slug = 'toys-games'),
    'Magnetic 60-Piece 3D STEM Building Tiles Set',
    'magnetic-60-piece-3d-building-tiles',
    'Translucent rainbow magnetic geometric tiles made from BPA-free ABS plastic with rounded rivets. Encourages spatial reasoning, architectural creativity, and engineering exploration in children.',
    69.00,
    45,
    '/uploads/products/toys-magnetic-3d-building-tiles.jpg',
    'APPROVED',
    NOW(),
    NOW()
)
ON CONFLICT (slug) DO UPDATE SET
    name = EXCLUDED.name,
    description = EXCLUDED.description,
    price = EXCLUDED.price,
    stock_quantity = EXCLUDED.stock_quantity,
    image_url = EXCLUDED.image_url,
    status = EXCLUDED.status,
    category_id = EXCLUDED.category_id,
    updated_at = NOW()
WHERE products.seller_id = EXCLUDED.seller_id OR products.seller_id IN (
    SELECT id FROM users WHERE email IN (
        'seller@technova.shopivo.demo',
        'seller@urbanstyle.shopivo.demo',
        'seller@homenest.shopivo.demo',
        'seller@beautybloom.shopivo.demo',
        'seller@fitzone.shopivo.demo',
        'r210724@rguktrkv.ac.in',
        'seller@securecommerce.dev'
    )
);

-- Product 90/101: Handcrafted Wooden Chess Set with Folding Storage Board
INSERT INTO products (
    seller_id,
    category_id,
    name,
    slug,
    description,
    price,
    stock_quantity,
    image_url,
    status,
    created_at,
    updated_at
) VALUES (
    (SELECT id FROM users WHERE email = 'seller@fitzone.shopivo.demo'),
    (SELECT id FROM categories WHERE slug = 'toys-games'),
    'Handcrafted Wooden Chess Set with Folding Storage Board',
    'handcrafted-wooden-chess-set',
    'Artisan carved Staunton chess pieces crafted from Sheesham and Boxwood with felted bases. The 12-inch polished wooden board folds in half with velvet-lined interior cutouts for each piece.',
    49.00,
    60,
    '/uploads/products/toys-handcrafted-wooden-chess-set.jpg',
    'APPROVED',
    NOW(),
    NOW()
)
ON CONFLICT (slug) DO UPDATE SET
    name = EXCLUDED.name,
    description = EXCLUDED.description,
    price = EXCLUDED.price,
    stock_quantity = EXCLUDED.stock_quantity,
    image_url = EXCLUDED.image_url,
    status = EXCLUDED.status,
    category_id = EXCLUDED.category_id,
    updated_at = NOW()
WHERE products.seller_id = EXCLUDED.seller_id OR products.seller_id IN (
    SELECT id FROM users WHERE email IN (
        'seller@technova.shopivo.demo',
        'seller@urbanstyle.shopivo.demo',
        'seller@homenest.shopivo.demo',
        'seller@beautybloom.shopivo.demo',
        'seller@fitzone.shopivo.demo',
        'r210724@rguktrkv.ac.in',
        'seller@securecommerce.dev'
    )
);

-- Product 91/101: Classic UNO Flip Double-Sided Card Game
INSERT INTO products (
    seller_id,
    category_id,
    name,
    slug,
    description,
    price,
    stock_quantity,
    image_url,
    status,
    created_at,
    updated_at
) VALUES (
    (SELECT id FROM users WHERE email = 'seller@fitzone.shopivo.demo'),
    (SELECT id FROM categories WHERE slug = 'toys-games'),
    'Classic UNO Flip Double-Sided Card Game',
    'classic-uno-flip-card-game',
    'The thrilling twist on classic UNO with a double-sided deck containing Light and Dark sides. Special Flip cards trigger intense penalties like Draw 5 and Skip Everyone for endless family game night fun.',
    19.00,
    100,
    '/uploads/products/toys-uno-flip-card-game.jpg',
    'APPROVED',
    NOW(),
    NOW()
)
ON CONFLICT (slug) DO UPDATE SET
    name = EXCLUDED.name,
    description = EXCLUDED.description,
    price = EXCLUDED.price,
    stock_quantity = EXCLUDED.stock_quantity,
    image_url = EXCLUDED.image_url,
    status = EXCLUDED.status,
    category_id = EXCLUDED.category_id,
    updated_at = NOW()
WHERE products.seller_id = EXCLUDED.seller_id OR products.seller_id IN (
    SELECT id FROM users WHERE email IN (
        'seller@technova.shopivo.demo',
        'seller@urbanstyle.shopivo.demo',
        'seller@homenest.shopivo.demo',
        'seller@beautybloom.shopivo.demo',
        'seller@fitzone.shopivo.demo',
        'r210724@rguktrkv.ac.in',
        'seller@securecommerce.dev'
    )
);

-- Product 92/101: Catan Strategy Board Game — Base Game Edition
INSERT INTO products (
    seller_id,
    category_id,
    name,
    slug,
    description,
    price,
    stock_quantity,
    image_url,
    status,
    created_at,
    updated_at
) VALUES (
    (SELECT id FROM users WHERE email = 'seller@fitzone.shopivo.demo'),
    (SELECT id FROM categories WHERE slug = 'toys-games'),
    'Catan Strategy Board Game — Base Game Edition',
    'catan-strategy-board-game-base',
    'Award-winning resource management and trading board game. Players harvest wool, grain, brick, lumber, and ore to build roads, settlements, and cities across the modular island of Catan.',
    79.00,
    35,
    '/uploads/products/toys-catan-strategy-board-game.jpg',
    'APPROVED',
    NOW(),
    NOW()
)
ON CONFLICT (slug) DO UPDATE SET
    name = EXCLUDED.name,
    description = EXCLUDED.description,
    price = EXCLUDED.price,
    stock_quantity = EXCLUDED.stock_quantity,
    image_url = EXCLUDED.image_url,
    status = EXCLUDED.status,
    category_id = EXCLUDED.category_id,
    updated_at = NOW()
WHERE products.seller_id = EXCLUDED.seller_id OR products.seller_id IN (
    SELECT id FROM users WHERE email IN (
        'seller@technova.shopivo.demo',
        'seller@urbanstyle.shopivo.demo',
        'seller@homenest.shopivo.demo',
        'seller@beautybloom.shopivo.demo',
        'seller@fitzone.shopivo.demo',
        'r210724@rguktrkv.ac.in',
        'seller@securecommerce.dev'
    )
);

-- Product 93/101: Super Soft Plush Teddy Bear with Satin Bow — 30cm
INSERT INTO products (
    seller_id,
    category_id,
    name,
    slug,
    description,
    price,
    stock_quantity,
    image_url,
    status,
    created_at,
    updated_at
) VALUES (
    (SELECT id FROM users WHERE email = 'seller@fitzone.shopivo.demo'),
    (SELECT id FROM categories WHERE slug = 'toys-games'),
    'Super Soft Plush Teddy Bear with Satin Bow — 30cm',
    'super-soft-plush-teddy-bear-30cm',
    'Ultra-huggable fluffy companion stuffed with 100% hypoallergenic PP cotton. Features safety-lock embroidered eyes, velvety soft honey-brown fur, and a stitched dark chocolate satin neck ribbon.',
    35.00,
    75,
    '/uploads/products/toys-plush-teddy-bear-satin-bow.jpg',
    'APPROVED',
    NOW(),
    NOW()
)
ON CONFLICT (slug) DO UPDATE SET
    name = EXCLUDED.name,
    description = EXCLUDED.description,
    price = EXCLUDED.price,
    stock_quantity = EXCLUDED.stock_quantity,
    image_url = EXCLUDED.image_url,
    status = EXCLUDED.status,
    category_id = EXCLUDED.category_id,
    updated_at = NOW()
WHERE products.seller_id = EXCLUDED.seller_id OR products.seller_id IN (
    SELECT id FROM users WHERE email IN (
        'seller@technova.shopivo.demo',
        'seller@urbanstyle.shopivo.demo',
        'seller@homenest.shopivo.demo',
        'seller@beautybloom.shopivo.demo',
        'seller@fitzone.shopivo.demo',
        'r210724@rguktrkv.ac.in',
        'seller@securecommerce.dev'
    )
);

-- Product 94/101: Happilo Premium California Roasted Almonds 500g
INSERT INTO products (
    seller_id,
    category_id,
    name,
    slug,
    description,
    price,
    stock_quantity,
    image_url,
    status,
    created_at,
    updated_at
) VALUES (
    (SELECT id FROM users WHERE email = 'seller@beautybloom.shopivo.demo'),
    (SELECT id FROM categories WHERE slug = 'grocery-daily-essentials'),
    'Happilo Premium California Roasted Almonds 500g',
    'happilo-premium-california-almonds-500g',
    '100% authentic California Nonpareil whole almonds, slowly dry-roasted without artificial preservatives or oil. Rich in plant protein, dietary fiber, vitamin E, and heart-healthy antioxidants.',
    49.00,
    70,
    '/uploads/products/grocery-happilo-california-almonds.jpg',
    'APPROVED',
    NOW(),
    NOW()
)
ON CONFLICT (slug) DO UPDATE SET
    name = EXCLUDED.name,
    description = EXCLUDED.description,
    price = EXCLUDED.price,
    stock_quantity = EXCLUDED.stock_quantity,
    image_url = EXCLUDED.image_url,
    status = EXCLUDED.status,
    category_id = EXCLUDED.category_id,
    updated_at = NOW()
WHERE products.seller_id = EXCLUDED.seller_id OR products.seller_id IN (
    SELECT id FROM users WHERE email IN (
        'seller@technova.shopivo.demo',
        'seller@urbanstyle.shopivo.demo',
        'seller@homenest.shopivo.demo',
        'seller@beautybloom.shopivo.demo',
        'seller@fitzone.shopivo.demo',
        'r210724@rguktrkv.ac.in',
        'seller@securecommerce.dev'
    )
);

-- Product 95/101: Organic India Tulsi Green Tea Leaves Tin 100g
INSERT INTO products (
    seller_id,
    category_id,
    name,
    slug,
    description,
    price,
    stock_quantity,
    image_url,
    status,
    created_at,
    updated_at
) VALUES (
    (SELECT id FROM users WHERE email = 'seller@beautybloom.shopivo.demo'),
    (SELECT id FROM categories WHERE slug = 'grocery-daily-essentials'),
    'Organic India Tulsi Green Tea Leaves Tin 100g',
    'organic-india-tulsi-green-tea-100g',
    'Certified organic blend of Rama, Krishna, and Vana Tulsi herbs with premium whole leaf green tea. Boosts immunity, naturally relieves daily stress, and improves metabolic vitality.',
    29.00,
    85,
    '/uploads/products/grocery-organic-tulsi-green-tea.jpg',
    'APPROVED',
    NOW(),
    NOW()
)
ON CONFLICT (slug) DO UPDATE SET
    name = EXCLUDED.name,
    description = EXCLUDED.description,
    price = EXCLUDED.price,
    stock_quantity = EXCLUDED.stock_quantity,
    image_url = EXCLUDED.image_url,
    status = EXCLUDED.status,
    category_id = EXCLUDED.category_id,
    updated_at = NOW()
WHERE products.seller_id = EXCLUDED.seller_id OR products.seller_id IN (
    SELECT id FROM users WHERE email IN (
        'seller@technova.shopivo.demo',
        'seller@urbanstyle.shopivo.demo',
        'seller@homenest.shopivo.demo',
        'seller@beautybloom.shopivo.demo',
        'seller@fitzone.shopivo.demo',
        'r210724@rguktrkv.ac.in',
        'seller@securecommerce.dev'
    )
);

-- Product 96/101: Dabur 100% Pure Raw Forest Honey — Glass Jar 500g
INSERT INTO products (
    seller_id,
    category_id,
    name,
    slug,
    description,
    price,
    stock_quantity,
    image_url,
    status,
    created_at,
    updated_at
) VALUES (
    (SELECT id FROM users WHERE email = 'seller@beautybloom.shopivo.demo'),
    (SELECT id FROM categories WHERE slug = 'grocery-daily-essentials'),
    'Dabur 100% Pure Raw Forest Honey — Glass Jar 500g',
    'dabur-pure-raw-forest-honey-500g',
    'Unadulterated raw forest honey tested for zero added sugar and full compliance with strict NMR purity standards. Natural sweet energy booster packed with essential enzymes and minerals.',
    39.00,
    80,
    '/uploads/products/grocery-dabur-pure-raw-forest-honey.jpg',
    'APPROVED',
    NOW(),
    NOW()
)
ON CONFLICT (slug) DO UPDATE SET
    name = EXCLUDED.name,
    description = EXCLUDED.description,
    price = EXCLUDED.price,
    stock_quantity = EXCLUDED.stock_quantity,
    image_url = EXCLUDED.image_url,
    status = EXCLUDED.status,
    category_id = EXCLUDED.category_id,
    updated_at = NOW()
WHERE products.seller_id = EXCLUDED.seller_id OR products.seller_id IN (
    SELECT id FROM users WHERE email IN (
        'seller@technova.shopivo.demo',
        'seller@urbanstyle.shopivo.demo',
        'seller@homenest.shopivo.demo',
        'seller@beautybloom.shopivo.demo',
        'seller@fitzone.shopivo.demo',
        'r210724@rguktrkv.ac.in',
        'seller@securecommerce.dev'
    )
);

-- Product 97/101: True Elements Rolled Oats with Chia & Flax Seeds 1kg
INSERT INTO products (
    seller_id,
    category_id,
    name,
    slug,
    description,
    price,
    stock_quantity,
    image_url,
    status,
    created_at,
    updated_at
) VALUES (
    (SELECT id FROM users WHERE email = 'seller@beautybloom.shopivo.demo'),
    (SELECT id FROM categories WHERE slug = 'grocery-daily-essentials'),
    'True Elements Rolled Oats with Chia & Flax Seeds 1kg',
    'true-elements-rolled-oats-seeds-1kg',
    '100% whole grain jumbo rolled oats blended with raw chia seeds and crunchy golden flaxseeds. Powerhouse of soluble beta-glucan fiber and plant omega-3s for energized guilt-free breakfasts.',
    35.00,
    75,
    '/uploads/products/grocery-true-elements-rolled-oats.jpg',
    'APPROVED',
    NOW(),
    NOW()
)
ON CONFLICT (slug) DO UPDATE SET
    name = EXCLUDED.name,
    description = EXCLUDED.description,
    price = EXCLUDED.price,
    stock_quantity = EXCLUDED.stock_quantity,
    image_url = EXCLUDED.image_url,
    status = EXCLUDED.status,
    category_id = EXCLUDED.category_id,
    updated_at = NOW()
WHERE products.seller_id = EXCLUDED.seller_id OR products.seller_id IN (
    SELECT id FROM users WHERE email IN (
        'seller@technova.shopivo.demo',
        'seller@urbanstyle.shopivo.demo',
        'seller@homenest.shopivo.demo',
        'seller@beautybloom.shopivo.demo',
        'seller@fitzone.shopivo.demo',
        'r210724@rguktrkv.ac.in',
        'seller@securecommerce.dev'
    )
);

-- Product 98/101: Patanjali Extra Virgin Cold Pressed Coconut Oil 500ml
INSERT INTO products (
    seller_id,
    category_id,
    name,
    slug,
    description,
    price,
    stock_quantity,
    image_url,
    status,
    created_at,
    updated_at
) VALUES (
    (SELECT id FROM users WHERE email = 'seller@beautybloom.shopivo.demo'),
    (SELECT id FROM categories WHERE slug = 'grocery-daily-essentials'),
    'Patanjali Extra Virgin Cold Pressed Coconut Oil 500ml',
    'patanjali-cold-pressed-coconut-oil-500ml',
    'Cold-extracted from fresh coconut milk without heat or chemical refining. Retains natural delicate aroma, medium-chain triglycerides (MCTs), and lauric acid for healthy cooking and skin nourishment.',
    39.00,
    90,
    '/uploads/products/grocery-cold-pressed-coconut-oil.jpg',
    'APPROVED',
    NOW(),
    NOW()
)
ON CONFLICT (slug) DO UPDATE SET
    name = EXCLUDED.name,
    description = EXCLUDED.description,
    price = EXCLUDED.price,
    stock_quantity = EXCLUDED.stock_quantity,
    image_url = EXCLUDED.image_url,
    status = EXCLUDED.status,
    category_id = EXCLUDED.category_id,
    updated_at = NOW()
WHERE products.seller_id = EXCLUDED.seller_id OR products.seller_id IN (
    SELECT id FROM users WHERE email IN (
        'seller@technova.shopivo.demo',
        'seller@urbanstyle.shopivo.demo',
        'seller@homenest.shopivo.demo',
        'seller@beautybloom.shopivo.demo',
        'seller@fitzone.shopivo.demo',
        'r210724@rguktrkv.ac.in',
        'seller@securecommerce.dev'
    )
);

-- Product 99/101: Catch Himalayan Pink Rock Salt Fine Crystals 1kg
INSERT INTO products (
    seller_id,
    category_id,
    name,
    slug,
    description,
    price,
    stock_quantity,
    image_url,
    status,
    created_at,
    updated_at
) VALUES (
    (SELECT id FROM users WHERE email = 'seller@beautybloom.shopivo.demo'),
    (SELECT id FROM categories WHERE slug = 'grocery-daily-essentials'),
    'Catch Himalayan Pink Rock Salt Fine Crystals 1kg',
    'catch-himalayan-pink-rock-salt-1kg',
    'Pristine hand-mined Himalayan pink rock salt rich in 84 natural trace minerals including iron, calcium, and magnesium. Adds smooth, balanced seasoning to everyday dishes without chemical anti-caking agents.',
    19.00,
    100,
    '/uploads/products/grocery-himalayan-pink-rock-salt.jpg',
    'APPROVED',
    NOW(),
    NOW()
)
ON CONFLICT (slug) DO UPDATE SET
    name = EXCLUDED.name,
    description = EXCLUDED.description,
    price = EXCLUDED.price,
    stock_quantity = EXCLUDED.stock_quantity,
    image_url = EXCLUDED.image_url,
    status = EXCLUDED.status,
    category_id = EXCLUDED.category_id,
    updated_at = NOW()
WHERE products.seller_id = EXCLUDED.seller_id OR products.seller_id IN (
    SELECT id FROM users WHERE email IN (
        'seller@technova.shopivo.demo',
        'seller@urbanstyle.shopivo.demo',
        'seller@homenest.shopivo.demo',
        'seller@beautybloom.shopivo.demo',
        'seller@fitzone.shopivo.demo',
        'r210724@rguktrkv.ac.in',
        'seller@securecommerce.dev'
    )
);

-- Product 100/101: Nescafe Gold Rich & Smooth Blend Instant Coffee 100g
INSERT INTO products (
    seller_id,
    category_id,
    name,
    slug,
    description,
    price,
    stock_quantity,
    image_url,
    status,
    created_at,
    updated_at
) VALUES (
    (SELECT id FROM users WHERE email = 'seller@beautybloom.shopivo.demo'),
    (SELECT id FROM categories WHERE slug = 'grocery-daily-essentials'),
    'Nescafe Gold Rich & Smooth Blend Instant Coffee 100g',
    'nescafe-gold-instant-coffee-100g',
    'Mastercrafted with mountain-grown Arabica beans roasted to golden perfection. Delivers a sophisticated aroma, silky crema layer, and rich rounded coffee taste in every spoonful.',
    45.00,
    80,
    '/uploads/products/grocery-nescafe-gold-instant-coffee.jpg',
    'APPROVED',
    NOW(),
    NOW()
)
ON CONFLICT (slug) DO UPDATE SET
    name = EXCLUDED.name,
    description = EXCLUDED.description,
    price = EXCLUDED.price,
    stock_quantity = EXCLUDED.stock_quantity,
    image_url = EXCLUDED.image_url,
    status = EXCLUDED.status,
    category_id = EXCLUDED.category_id,
    updated_at = NOW()
WHERE products.seller_id = EXCLUDED.seller_id OR products.seller_id IN (
    SELECT id FROM users WHERE email IN (
        'seller@technova.shopivo.demo',
        'seller@urbanstyle.shopivo.demo',
        'seller@homenest.shopivo.demo',
        'seller@beautybloom.shopivo.demo',
        'seller@fitzone.shopivo.demo',
        'r210724@rguktrkv.ac.in',
        'seller@securecommerce.dev'
    )
);

-- Product 101/101: Pipe Cleaner Craft Kit – Multicolour (Test Product)
INSERT INTO products (
    seller_id,
    category_id,
    name,
    slug,
    description,
    price,
    stock_quantity,
    image_url,
    status,
    created_at,
    updated_at
) VALUES (
    (SELECT id FROM users WHERE email = 'r210724@rguktrkv.ac.in'),
    (SELECT id FROM categories WHERE slug = 'books-stationery'),
    'Pipe Cleaner Craft Kit – Multicolour (Test Product)',
    'pipe-cleaner-craft-kit-multicolour-test-product',
    'Multicolour pipe cleaner craft kit suitable for DIY flower making, creative school projects, handmade decorations and artistic activities. Flexible and easy-to-shape pipe cleaners help create flowers, animals, decorative objects and other handmade crafts. Ideal for students, beginners and craft enthusiasts.',
    1.00,
    100,
    '/uploads/products/craft-multicolour-pipe-cleaner-kit.jpg',
    'APPROVED',
    NOW(),
    NOW()
)
ON CONFLICT (slug) DO UPDATE SET
    name = EXCLUDED.name,
    description = EXCLUDED.description,
    price = EXCLUDED.price,
    stock_quantity = EXCLUDED.stock_quantity,
    image_url = EXCLUDED.image_url,
    status = EXCLUDED.status,
    category_id = EXCLUDED.category_id,
    updated_at = NOW()
WHERE products.seller_id = EXCLUDED.seller_id OR products.seller_id IN (
    SELECT id FROM users WHERE email IN (
        'seller@technova.shopivo.demo',
        'seller@urbanstyle.shopivo.demo',
        'seller@homenest.shopivo.demo',
        'seller@beautybloom.shopivo.demo',
        'seller@fitzone.shopivo.demo',
        'r210724@rguktrkv.ac.in',
        'seller@securecommerce.dev'
    )
);
