package com.hxku_terminal.trading;

import java.math.BigDecimal;
import java.util.Optional;
import java.util.UUID;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

@Service
@Profile("demo")
class DemoWallets {
    private final JdbcTemplate jdbc;
    private final MockSwapExecutor executor;

    DemoWallets(JdbcTemplate jdbc, MockSwapExecutor executor) {
        this.jdbc = jdbc;
        this.executor = executor;
    }

    WalletInfo create(UUID user) {
        UUID wallet = UUID.randomUUID();
        String address = executor.address(wallet);
        jdbc.update("INSERT INTO demo_wallets (id, user_id, address, balance_sol, can_trade) VALUES (?, ?, ?, 1, TRUE)",
            wallet, user, address);
        return new WalletInfo(wallet, user, address, true, BigDecimal.ONE);
    }

    Optional<WalletInfo> find(UUID wallet, UUID user) {
        return jdbc.query("SELECT address, can_trade, balance_sol FROM demo_wallets WHERE id = ? AND user_id = ?",
            (row, index) -> new WalletInfo(wallet, user, row.getString(1), row.getBoolean(2), row.getBigDecimal(3)),
            wallet, user).stream().findFirst();
    }

    record WalletInfo(UUID walletId, UUID userId, String address, boolean canTrade, BigDecimal balanceSol) {}
}
