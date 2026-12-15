INSERT INTO categories (name) VALUES ('Electronics'), ('Books'), ('Home');

INSERT INTO products (name, description, price, stock_quantity, category_id, created_at, updated_at)
SELECT 'Wireless Headphones', 'Over-ear Bluetooth headphones', 2499.00, 50, id, NOW(), NOW() FROM categories WHERE name = 'Electronics';
INSERT INTO products (name, description, price, stock_quantity, category_id, created_at, updated_at)
SELECT 'Mechanical Keyboard', 'Compact 75% keyboard', 4999.00, 30, id, NOW(), NOW() FROM categories WHERE name = 'Electronics';
INSERT INTO products (name, description, price, stock_quantity, category_id, created_at, updated_at)
SELECT 'Clean Code', 'A handbook of agile software craftsmanship', 899.00, 100, id, NOW(), NOW() FROM categories WHERE name = 'Books';
INSERT INTO products (name, description, price, stock_quantity, category_id, created_at, updated_at)
SELECT 'Designing Data-Intensive Applications', 'Martin Kleppmann', 1299.00, 80, id, NOW(), NOW() FROM categories WHERE name = 'Books';
INSERT INTO products (name, description, price, stock_quantity, category_id, created_at, updated_at)
SELECT 'Desk Lamp', 'LED lamp with adjustable brightness', 799.00, 60, id, NOW(), NOW() FROM categories WHERE name = 'Home';
INSERT INTO products (name, description, price, stock_quantity, category_id, created_at, updated_at)
SELECT 'Coffee Mug Set', 'Set of 4 ceramic mugs', 599.00, 120, id, NOW(), NOW() FROM categories WHERE name = 'Home';