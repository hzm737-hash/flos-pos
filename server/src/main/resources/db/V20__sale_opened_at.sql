-- When the bill of a receipt was opened (parked): the day it belongs to, as on the till. NULL = same as created_at.
ALTER TABLE sales ADD COLUMN opened_at BIGINT;
