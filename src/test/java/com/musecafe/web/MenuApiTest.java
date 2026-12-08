package com.musecafe.web;

import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.not;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.musecafe.common.Money;
import com.musecafe.config.SampleMenuData;
import com.musecafe.menu.service.MenuService;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.test.web.servlet.MockMvc;

/**
 * {@code GET /api/menu} over HTTP against the isolated in-memory test database. Each test creates its own uniquely
 * named categories and inspects only those, because the Spring test context (and its database) is shared.
 */
@SpringBootTest
@AutoConfigureMockMvc
class MenuApiTest {

    @Autowired
    private MockMvc mvc;

    @Autowired
    private ObjectMapper json;

    @Autowired
    private MenuService menuService;

    @Autowired
    private ApplicationContext context;

    private static Money money(String amount) {
        return Money.of(new BigDecimal(amount));
    }

    private JsonNode menu() throws Exception {
        return json.readTree(mvc.perform(get("/api/menu")).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString()).get("data");
    }

    private static List<JsonNode> inCategories(JsonNode menu, String... categoryNames) {
        List<JsonNode> items = new ArrayList<>();
        for (JsonNode item : menu) {
            if (List.of(categoryNames).contains(item.get("categoryName").asText())) {
                items.add(item);
            }
        }
        return items;
    }

    @Test
    void menuIsPublicOrderedAndPricesAreExactTwoDecimalStrings() throws Exception {
        String suffix = " " + UUID.randomUUID();
        UUID drinks = menuService.createCategory("Drinks" + suffix, null, 1, null);
        UUID food = menuService.createCategory("Food" + suffix, null, 2, null);
        UUID toast = menuService.addMenuItem(food, "Toast", null, money("8.5"), null);
        UUID espresso = menuService.addMenuItem(drinks, "Espresso", null, money("3"), null);
        UUID latte = menuService.addMenuItem(drinks, "Latte", null, money("4.25"), null);

        mvc.perform(get("/api/menu"))                           // no token: the menu is public
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data").isArray());

        List<JsonNode> items = inCategories(menu(), "Drinks" + suffix, "Food" + suffix);
        assertEquals(List.of(espresso.toString(), latte.toString(), toast.toString()),
                items.stream().map(i -> i.get("menuItemId").asText()).toList(), "category order, then item name");

        JsonNode espressoJson = items.get(0);
        assertTrue(espressoJson.get("price").isTextual(), "price is a JSON string, never a binary number");
        assertEquals("3.00", espressoJson.get("price").asText());
        assertEquals("4.25", items.get(1).get("price").asText());
        assertEquals("8.50", items.get(2).get("price").asText());
        assertEquals("Drinks" + suffix, espressoJson.get("categoryName").asText());
        assertTrue(espressoJson.get("orderable").asBoolean());
        assertEquals(List.of("categoryName", "menuItemId", "name", "orderable", "price"),
                fieldNames(espressoJson), "only the summary fields are exposed");
    }

    @Test
    void unavailableAndRetiredItemsAreNotListed() throws Exception {
        String category = "Seasonal " + UUID.randomUUID();
        UUID seasonal = menuService.createCategory(category, null, 9, null);
        UUID listed = menuService.addMenuItem(seasonal, "Gingerbread Latte", null, money("5.25"), null);
        UUID paused = menuService.addMenuItem(seasonal, "Eggnog Latte", null, money("5.50"), null);
        UUID retired = menuService.addMenuItem(seasonal, "Pumpkin Pie", null, money("4.00"), null);
        menuService.setAvailability(paused, false, null);
        menuService.retireMenuItem(retired, null);

        List<JsonNode> items = inCategories(menu(), category);
        assertEquals(List.of(listed.toString()), items.stream().map(i -> i.get("menuItemId").asText()).toList());
    }

    @Test
    void anInvalidTokenDoesNotBlockThePublicMenuAndOtherMethodsAre405() throws Exception {
        mvc.perform(get("/api/menu").header("Authorization", "Bearer not-a-session")).andExpect(status().isOk());
        mvc.perform(post("/api/menu")).andExpect(status().isMethodNotAllowed()).andExpect(header().string("Allow", "GET"));
    }

    @Test
    void developmentSampleDataIsNeverLoadedIntoTheTestDatabase() throws Exception {
        assertTrue(context.getBeansOfType(SampleMenuData.class).isEmpty(), "the sample-data runner is not created");
        mvc.perform(get("/api/menu"))
                .andExpect(jsonPath("$.data[*].categoryName", not(hasItem("Coffee"))))
                .andExpect(jsonPath("$.data[*].name", not(hasItem("Butter Croissant"))));
    }

    private static List<String> fieldNames(JsonNode node) {
        List<String> names = new ArrayList<>();
        node.fieldNames().forEachRemaining(names::add);
        names.sort(String::compareTo);
        return names;
    }
}
