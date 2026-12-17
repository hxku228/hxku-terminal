package com.hxku_terminal.tracking;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest(properties = {
    "spring.datasource.url=jdbc:h2:mem:tracking-calls;MODE=PostgreSQL",
    "spring.datasource.username=sa", "spring.datasource.password="
})
@AutoConfigureMockMvc
class CallApiTest {
    private static final String PATH = "/api/v1/tracking/calls";
    private static final String MINT = "BSBkEGZfkitKTHVaC8VvCJ37Fj5r7XjssBeesic6mjwZ";

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper mapper;
    @MockitoBean JwtDecoder decoder;
    @MockitoBean TrackingClients clients;

    @Test
    void storesMarketSnapshotAndReplaysEvenIfMarketDataIsDown() throws Exception {
        var user = UUID.randomUUID();
        var other = UUID.randomUUID();
        var key = UUID.randomUUID();
        var body = mapper.createObjectNode().put("mint", MINT).put("text", "Наблюдаю");
        when(clients.token(MINT, "token")).thenReturn(new TrackingClients.TokenData(MINT, "MEME", new BigDecimal("0.01")));

        var request = post(PATH).with(jwt().jwt(b -> b.subject(user.toString()))).header("Idempotency-Key", key)
            .contentType(MediaType.APPLICATION_JSON);
        var created = mvc.perform(request.content(body.toString())).andExpect(status().isCreated())
            .andExpect(jsonPath("$.tokenSymbol").value("MEME")).andExpect(jsonPath("$.priceUsdAtPublication").value(0.01))
            .andReturn().getResponse().getContentAsString();
        var id = mapper.readTree(created).path("id").asText();
        when(clients.token(MINT, "token")).thenThrow(new IllegalStateException("market-data offline"));
        var replay = mvc.perform(request.content(body.toString())).andExpect(status().isCreated())
            .andReturn().getResponse().getContentAsString();
        assertEquals(mapper.readTree(created), mapper.readTree(replay));
        mvc.perform(request.content(body.put("text", "Другое сообщение").toString())).andExpect(status().isConflict());

        mvc.perform(get(PATH).with(jwt().jwt(b -> b.subject(other.toString()))))
            .andExpect(status().isOk()).andExpect(jsonPath("$.content[0].id").value(id));
        mvc.perform(delete(PATH + "/" + id).with(jwt().jwt(b -> b.subject(other.toString()))))
            .andExpect(status().isNotFound());
        mvc.perform(delete(PATH + "/" + id).with(jwt().jwt(b -> b.subject(user.toString()))))
            .andExpect(status().isNoContent());
        mvc.perform(get(PATH).with(jwt().jwt(b -> b.subject(other.toString()))))
            .andExpect(status().isOk()).andExpect(jsonPath("$.content").isEmpty());
        verify(clients, times(1)).token(MINT, "token");
    }
}
