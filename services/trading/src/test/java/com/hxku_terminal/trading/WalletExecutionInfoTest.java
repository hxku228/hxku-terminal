package com.hxku_terminal.trading;

import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(DemoWalletController.class)
@Import(SecurityConfiguration.class)
@ActiveProfiles("demo")
class WalletExecutionInfoTest {
    @Autowired MockMvc mvc;
    @MockitoBean JwtDecoder decoder;
    @MockitoBean DemoWallets wallets;

    @Test
    void requiresServiceAudienceAndScopeAndChecksOwner() throws Exception {
        var owner = UUID.randomUUID();
        var wallet = UUID.randomUUID();
        var path = "/internal/v1/wallets/" + wallet + "/execution-info";
        var scope = new SimpleGrantedAuthority("SCOPE_trading:wallet:read");
        when(wallets.find(wallet, owner)).thenReturn(Optional.of(
            new DemoWallets.WalletInfo(wallet, owner, "test-address", true, BigDecimal.ONE)));

        mvc.perform(get(path).param("userId", owner.toString())).andExpect(status().isUnauthorized());
        mvc.perform(get(path).param("userId", owner.toString()).with(jwt()))
            .andExpect(status().isForbidden())
            .andExpect(content().contentTypeCompatibleWith("application/problem+json"));
        mvc.perform(get(path).param("userId", owner.toString()).with(jwt().authorities(scope)))
            .andExpect(status().isForbidden());
        mvc.perform(get(path).param("userId", owner.toString()).with(jwt().jwt(b -> b.audience(List.of("trading-service")))))
            .andExpect(status().isForbidden());
        var service = jwt().jwt(b -> b.audience(List.of("trading-service"))).authorities(scope);
        mvc.perform(get(path).param("userId", owner.toString()).with(service)).andExpect(status().isOk())
            .andExpect(jsonPath("$.walletId").value(wallet.toString())).andExpect(jsonPath("$.canTrade").value(true));
        mvc.perform(get(path).param("userId", UUID.randomUUID().toString()).with(service)).andExpect(status().isNotFound());
    }
}
