package com.hxku_terminal.tracking;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

@SpringBootTest(properties = {
    "spring.datasource.url=${TEST_DB_URL:jdbc:h2:mem:tracking;MODE=PostgreSQL}",
    "spring.datasource.username=${TEST_DB_USER:sa}",
    "spring.datasource.password=${TEST_DB_PASSWORD:}"
})
@AutoConfigureMockMvc
class TrackedWalletApiTest {
    private static final String WALLETS = "/api/v1/tracking/wallets";
    private static final String ADDRESS = "9AuDJoa2bDgcN2fisM9nBWdunvdNiyDiZo2dFCkArq2T";
    private static final String OTHER_ADDRESS = "BSBkEGZfkitKTHVaC8VvCJ37Fj5r7XjssBeesic6mjwZ";

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper mapper;
    @MockitoBean JwtDecoder decoder;

    @Test
    void createsUpdatesListsAndRemovesOnlyOwnedWallets() throws Exception {
        UUID user = UUID.randomUUID();
        UUID otherUser = UUID.randomUUID();
        String firstId = body(create(user, UUID.randomUUID(), request(ADDRESS)).andExpect(status().isCreated()))
            .path("id").asText();
        String path = WALLETS + "/" + firstId;
        create(user, UUID.randomUUID(), request(OTHER_ADDRESS)).andExpect(status().isCreated());

        mvc.perform(patch(path).contentType(MediaType.APPLICATION_JSON)
            .content("{\"notificationsEnabled\":false}").with(auth(user)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.notificationsEnabled").value(false))
            .andExpect(jsonPath("$.walletAddress").value(ADDRESS))
            .andExpect(jsonPath("$.label").value("Автор"));
        mvc.perform(get(path).with(auth(user))).andExpect(status().isOk())
            .andExpect(jsonPath("$.notificationsEnabled").value(false));

        mvc.perform(get(WALLETS).param("size", "1").with(auth(user))).andExpect(status().isOk())
            .andExpect(jsonPath("$.content.length()").value(1))
            .andExpect(jsonPath("$.totalElements").value(2))
            .andExpect(jsonPath("$.totalPages").value(2));
        mvc.perform(get(WALLETS).param("page", "2").param("size", "1").with(auth(user)))
            .andExpect(status().isOk()).andExpect(jsonPath("$.content").isEmpty());
        mvc.perform(get(WALLETS).with(auth(otherUser))).andExpect(status().isOk())
            .andExpect(jsonPath("$.totalElements").value(0));
        mvc.perform(get(path).with(auth(otherUser))).andExpect(status().isNotFound());
        mvc.perform(patch(path).contentType(MediaType.APPLICATION_JSON)
            .content("{\"label\":\"чужой\"}").with(auth(otherUser))).andExpect(status().isNotFound());
        mvc.perform(delete(path).with(auth(otherUser))).andExpect(status().isNotFound());

        mvc.perform(delete(path).with(auth(user))).andExpect(status().isNoContent());
        mvc.perform(get(path).with(auth(user))).andExpect(status().isNotFound());
        var readded = body(create(user, UUID.randomUUID(), request(ADDRESS)).andExpect(status().isCreated()));
        assertNotEquals(firstId, readded.path("id").asText());
    }

    @Test
    void replaysOriginalResponseAndScopesTheKeyToTheOwner() throws Exception {
        UUID user = UUID.randomUUID();
        UUID key = UUID.randomUUID();
        String input = request(ADDRESS);
        JsonNode original = body(create(user, key, input).andExpect(status().isCreated()));
        mvc.perform(patch(WALLETS + "/" + original.path("id").asText())
            .contentType(MediaType.APPLICATION_JSON).content("{\"label\":\"Новое имя\"}").with(auth(user)))
            .andExpect(status().isOk());
        String reordered = "{\"notificationsEnabled\":true,\"label\":\"Автор\",\"walletAddress\":\"" + ADDRESS + "\"}";
        assertEquals(original, body(create(user, key, reordered).andExpect(status().isCreated())));
        create(user, key, request(OTHER_ADDRESS)).andExpect(status().isConflict())
            .andExpect(content().contentTypeCompatibleWith("application/problem+json"));

        UUID retryKey = UUID.randomUUID();
        create(user, retryKey, input).andExpect(status().isConflict());
        create(user, retryKey, request(OTHER_ADDRESS)).andExpect(status().isCreated());
        JsonNode other = body(create(UUID.randomUUID(), key, input).andExpect(status().isCreated()));
        assertNotEquals(original.path("id"), other.path("id"));
    }

    @Test
    void simultaneousRetriesCreateOneWallet() throws Exception {
        UUID user = UUID.randomUUID();
        UUID key = UUID.randomUUID();
        var start = new CountDownLatch(1);
        var pool = Executors.newFixedThreadPool(2);
        try {
            java.util.concurrent.Callable<JsonNode> send = () -> {
                start.await();
                return body(create(user, key, request(ADDRESS)).andExpect(status().isCreated()));
            };
            var first = pool.submit(send);
            var second = pool.submit(send);
            start.countDown();
            assertEquals(first.get(10, TimeUnit.SECONDS), second.get(10, TimeUnit.SECONDS));
        } finally {
            pool.shutdownNow();
        }
        mvc.perform(get(WALLETS).with(auth(user))).andExpect(status().isOk())
            .andExpect(jsonPath("$.totalElements").value(1));
    }

    @Test
    void rejectsInvalidInputAndUnauthorizedRequestsWithProblemDetails() throws Exception {
        UUID user = UUID.randomUUID();
        mvc.perform(get(WALLETS)).andExpect(status().isUnauthorized())
            .andExpect(content().contentTypeCompatibleWith("application/problem+json"));
        mvc.perform(get(WALLETS).with(jwt().jwt(token -> token.subject("non-uuid"))))
            .andExpect(status().isUnauthorized());
        mvc.perform(post(WALLETS).contentType(MediaType.APPLICATION_JSON).content(request(ADDRESS)).with(auth(user)))
            .andExpect(status().isBadRequest())
            .andExpect(content().contentTypeCompatibleWith("application/problem+json"));
        create(user, UUID.randomUUID(), request("not-an-address")).andExpect(status().isBadRequest());
        mvc.perform(get(WALLETS).param("size", "101").with(auth(user))).andExpect(status().isBadRequest());
        mvc.perform(get(WALLETS + "/1-1-1-1-1").with(auth(user))).andExpect(status().isBadRequest());
        for (String invalidPatch : new String[]{"{}", "{\"label\":null}", "{\"walletAddress\":\"abc\"}"}) {
            mvc.perform(patch(WALLETS + "/" + UUID.randomUUID()).contentType(MediaType.APPLICATION_JSON)
                .content(invalidPatch).with(auth(user))).andExpect(status().isBadRequest());
        }
    }

    private ResultActions create(UUID user, UUID key, String request) throws Exception {
        return mvc.perform(post(WALLETS).with(auth(user)).header("Idempotency-Key", key)
            .contentType(MediaType.APPLICATION_JSON).content(request));
    }

    private JsonNode body(ResultActions result) throws Exception {
        return mapper.readTree(result.andReturn().getResponse().getContentAsByteArray());
    }

    private static RequestPostProcessor auth(UUID user) {
        return jwt().jwt(token -> token.subject(user.toString()));
    }

    private static String request(String address) {
        return """
            {"walletAddress":"%s","label":"Автор","notificationsEnabled":true}
            """.formatted(address);
    }
}
