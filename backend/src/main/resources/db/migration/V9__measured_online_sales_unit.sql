ALTER TABLE sale_rule ADD COLUMN portion_sales_unit text
    CHECK (portion_sales_unit IS NULL OR
        (kind = 'measured' AND char_length(btrim(portion_sales_unit)) BETWEEN 1 AND 24));
