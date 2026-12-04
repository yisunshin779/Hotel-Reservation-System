-- UC10 explicitly makes a customer's cancellation reason optional.
-- Keep a non-null empty snapshot for an omitted reason, without inventing a reason for the customer.
ALTER TABLE hotel.reservation_cancellations DROP CONSTRAINT reservation_cancellations_reason_check;
