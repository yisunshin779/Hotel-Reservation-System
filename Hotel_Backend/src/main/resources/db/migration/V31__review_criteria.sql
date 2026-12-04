-- UC12 names four criteria. Old reviews have no invented scores for the two missing criteria.
ALTER TABLE hotel.reviews ADD COLUMN location_score integer,
 ADD COLUMN amenities_score integer,
 ADD CONSTRAINT ck_reviews_location_score CHECK(location_score BETWEEN 1 AND 5),
 ADD CONSTRAINT ck_reviews_amenities_score CHECK(amenities_score BETWEEN 1 AND 5);
