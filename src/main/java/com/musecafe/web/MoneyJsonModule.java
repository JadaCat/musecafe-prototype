package com.musecafe.web;

import com.fasterxml.jackson.core.JsonGenerator;
import com.fasterxml.jackson.databind.JsonSerializer;
import com.fasterxml.jackson.databind.SerializerProvider;
import com.fasterxml.jackson.databind.module.SimpleModule;
import com.musecafe.common.Money;
import java.io.IOException;

/**
 * JSON form of {@link Money} for the API (Milestone 2 P2): a string with exactly two decimals, for example
 * {@code "4.50"}. A string (not a JSON number) keeps the exact amount for every client; JavaScript, for example,
 * would read the number {@code 4.50} as the binary double {@code 4.5}. Without this module Jackson would write the
 * bean properties ({@code {"amount": 4.5, "zero": false}}).
 * <p>
 * Spring Boot registers every Jackson {@code Module} bean with its {@code ObjectMapper}.
 */
@SuppressWarnings("serial")
public class MoneyJsonModule extends SimpleModule {

    public MoneyJsonModule() {
        super("MuseCafeMoney");
        addSerializer(Money.class, new JsonSerializer<>() {
            @Override
            public void serialize(Money value, JsonGenerator generator, SerializerProvider serializers) throws IOException {
                generator.writeString(value.getAmount().toPlainString());   // Money always has scale 2
            }
        });
    }
}
