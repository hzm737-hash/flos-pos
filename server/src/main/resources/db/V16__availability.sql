-- What is sold out now ("Vyprodáno"), sent by a till at once when the staff switch a dish or an extra off.
-- Web and table orders with something sold out are turned away, the website and the QR menu grey it out.
CREATE TABLE availability (
    org_id BIGINT NOT NULL PRIMARY KEY REFERENCES orgs(id),
    data TEXT NOT NULL,
    updated_at BIGINT NOT NULL
);
