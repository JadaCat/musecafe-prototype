package com.musecafe.web;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.musecafe.common.Money;
import java.math.BigDecimal;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

/** Money is written as an exact two-decimal JSON string, by the module and by the application's ObjectMapper. */
@SpringBootTest
class MoneyJsonModuleTest {

    @Autowired
    private ObjectMapper applicationMapper;

    @Test
    void moneyIsAnExactTwoDecimalString() throws Exception {
        ObjectMapper mapper = new ObjectMapper().registerModule(new MoneyJsonModule());
        assertEquals("\"4.50\"", mapper.writeValueAsString(Money.of(new BigDecimal("4.5"))));
        assertEquals("\"3.00\"", mapper.writeValueAsString(Money.of(new BigDecimal("3"))));
        assertEquals("\"0.30\"", mapper.writeValueAsString(Money.of(new BigDecimal("0.1").add(new BigDecimal("0.2")))));
        assertEquals("\"1234567.89\"", mapper.writeValueAsString(Money.of(new BigDecimal("1234567.89"))));
        assertEquals("\"2.68\"", mapper.writeValueAsString(Money.of(new BigDecimal("2.675"))), "Money rounds half up");
    }

    @Test
    void theApplicationObjectMapperUsesTheModule() throws Exception {
        assertEquals("{\"price\":\"4.50\"}",
                applicationMapper.writeValueAsString(Map.of("price", Money.of(new BigDecimal("4.50")))));
    }
}
