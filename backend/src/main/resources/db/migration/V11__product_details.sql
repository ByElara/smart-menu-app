ALTER TABLE product
    ADD COLUMN ingredients text CHECK (char_length(ingredients) <= 1000),
    ADD COLUMN portion_description text CHECK (char_length(portion_description) <= 160);
