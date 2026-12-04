-- How a receipt was paid in detail: a mixed payment ("MEAL_VOUCHER:15000,CASH:4900") and whether the bank
-- confirmed a QR or transfer payment (WAITING, UNDERPAID, CONFIRMED). Shown in the CSV and POHODA exports.
ALTER TABLE sales ADD COLUMN payment_parts VARCHAR(400);
ALTER TABLE sales ADD COLUMN bank_status VARCHAR(20);
