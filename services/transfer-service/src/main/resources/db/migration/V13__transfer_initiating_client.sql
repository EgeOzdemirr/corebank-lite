-- The service that started a transfer on a customer's behalf (ADR-0026): open-banking-service relays a payment the
-- customer authorised. Null when the maker asked transfer-service directly. Only open banking payments have one.
ALTER TABLE transfer ADD COLUMN initiating_client VARCHAR(64);
ALTER TABLE transfer ADD CONSTRAINT transfer_initiating_client_channel_ck
    CHECK (initiating_client IS NULL OR channel = 'OPEN_BANKING');
