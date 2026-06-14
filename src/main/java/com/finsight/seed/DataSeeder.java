package com.finsight.seed;

import com.finsight.config.FinSightProperties;
import com.finsight.config.FinSightProperties.WatchedCompany;
import com.finsight.domain.AppUser;
import com.finsight.domain.Portfolio;
import com.finsight.repository.PortfolioRepository;
import com.finsight.repository.UserRepository;
import com.finsight.service.HistoryBackfillService;
import com.finsight.service.MarketIntelService;
import com.finsight.service.WatchlistService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.List;

/**
 * First-run bootstrap: seeds the default watchlist, backfills price history for every tracked
 * stock (so charts and risk metrics are meaningful immediately), and creates a sample portfolio.
 * Runs before the optional startup pipeline ({@link ApplicationRunner}s precede ApplicationReadyEvent).
 * Idempotent.
 */
@Component
public class DataSeeder implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(DataSeeder.class);

    private final WatchlistService watchlistService;
    private final HistoryBackfillService backfill;
    private final MarketIntelService marketIntelService;
    private final PortfolioRepository portfolioRepository;
    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final FinSightProperties properties;

    public DataSeeder(WatchlistService watchlistService,
                      HistoryBackfillService backfill,
                      MarketIntelService marketIntelService,
                      PortfolioRepository portfolioRepository,
                      UserRepository userRepository,
                      PasswordEncoder passwordEncoder,
                      FinSightProperties properties) {
        this.watchlistService = watchlistService;
        this.backfill = backfill;
        this.marketIntelService = marketIntelService;
        this.portfolioRepository = portfolioRepository;
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.properties = properties;
    }

    @Override
    public void run(ApplicationArguments args) {
        watchlistService.ensureSeeded();
        marketIntelService.ensureSeeded();
        seedDemoUser();

        int days = properties.seed().historyDays();
        int seeded = 0;
        for (WatchedCompany company : watchlistService.active()) {
            backfill.backfillIfSparse(company, days);
            seeded++;
        }
        if (days > 0 && seeded > 0) {
            log.info("DataSeeder: ensured up to {} days of history for {} stocks", days, seeded);
        }

        seedPortfolio();
    }

    private void seedPortfolio() {
        if (portfolioRepository.count() > 0) {
            return;
        }
        FinSightProperties.PortfolioConfig cfg = properties.portfolio();
        List<Portfolio.Holding> holdings = cfg.holdings().stream()
                .map(h -> new Portfolio.Holding(h.symbol(), h.quantity(), h.avgCost()))
                .toList();
        portfolioRepository.save(Portfolio.builder()
                .name(cfg.name())
                .holdings(holdings)
                .createdAt(Instant.now())
                .build());
        log.info("DataSeeder: created sample portfolio '{}' with {} holdings", cfg.name(), holdings.size());
    }

    private void seedDemoUser() {
        if (userRepository.existsByEmail("demo@dalalai.com")) {
            return;
        }
        userRepository.save(AppUser.builder()
                .email("demo@dalalai.com")
                .passwordHash(passwordEncoder.encode("demo123"))
                .displayName("Demo User")
                .role("ROLE_USER")
                .createdAt(Instant.now())
                .build());
        log.info("DataSeeder: created demo user demo@dalalai.com / demo123");
    }
}
