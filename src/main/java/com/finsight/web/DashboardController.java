package com.finsight.web;

import com.finsight.agent.ConvictionEngine;
import com.finsight.analyzer.CandlestickService;
import com.finsight.compliance.ComplianceAuditService;
import com.finsight.repository.AlertRepository;
import com.finsight.repository.PipelineRunRepository;
import com.finsight.service.CompanyService;
import com.finsight.service.DashboardService;
import com.finsight.service.DecisionService;
import com.finsight.service.MarketIntelService;
import com.finsight.service.PortfolioRiskService;
import com.finsight.service.StockStatsService;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;

/** Serves the server-rendered Thymeleaf pages: dashboard, company drill-down, run history. */
@Controller
public class DashboardController {

    private final DashboardService dashboardService;
    private final CompanyService companyService;
    private final PortfolioRiskService portfolioRiskService;
    private final ComplianceAuditService auditService;
    private final ConvictionEngine convictionEngine;
    private final MarketIntelService marketIntelService;
    private final CandlestickService candlestickService;
    private final DecisionService decisionService;
    private final StockStatsService statsService;
    private final PipelineRunRepository runRepository;
    private final AlertRepository alertRepository;

    public DashboardController(DashboardService dashboardService,
                               CompanyService companyService,
                               PortfolioRiskService portfolioRiskService,
                               ComplianceAuditService auditService,
                               ConvictionEngine convictionEngine,
                               MarketIntelService marketIntelService,
                               CandlestickService candlestickService,
                               DecisionService decisionService,
                               StockStatsService statsService,
                               PipelineRunRepository runRepository,
                               AlertRepository alertRepository) {
        this.dashboardService = dashboardService;
        this.companyService = companyService;
        this.portfolioRiskService = portfolioRiskService;
        this.auditService = auditService;
        this.convictionEngine = convictionEngine;
        this.marketIntelService = marketIntelService;
        this.candlestickService = candlestickService;
        this.decisionService = decisionService;
        this.statsService = statsService;
        this.runRepository = runRepository;
        this.alertRepository = alertRepository;
    }

    @GetMapping("/")
    public String dashboard(Model model, java.security.Principal principal) {
        var data = dashboardService.load();
        model.addAttribute("data", data);
        boolean loggedIn = principal != null;
        model.addAttribute("username", loggedIn ? principal.getName() : null);
        // At-a-glance DalalAI verdict per watchlist row (premium — logged-in only).
        if (loggedIn) {
            java.util.Map<String, DecisionService.DecisionView> verdicts = new java.util.LinkedHashMap<>();
            for (var row : data.rows()) {
                verdicts.put(row.symbol(), decisionService.decide(row.symbol(), row.name()));
            }
            model.addAttribute("verdicts", verdicts);
        }
        return "dashboard";
    }

    @GetMapping("/company/{symbol}")
    public String company(@PathVariable String symbol, Model model, java.security.Principal principal) {
        var c = companyService.load(symbol);
        model.addAttribute("c", c);
        boolean loggedIn = principal != null;
        model.addAttribute("loggedIn", loggedIn);
        // Full key-statistics panel (public — standard data).
        if (c.hasData()) {
            model.addAttribute("stats", statsService.stats(symbol));
        }
        // Candlestick analysis + the DalalAI verdict are premium — logged-in users only.
        if (loggedIn) {
            model.addAttribute("candles", candlestickService.analyze(symbol, c.name()));
            model.addAttribute("decision", decisionService.decide(symbol, c.name()));
        }
        return "company";
    }

    @GetMapping("/runs")
    public String runs(Model model) {
        model.addAttribute("runs", runRepository.findTop20ByOrderByStartedAtDesc());
        model.addAttribute("alerts", alertRepository.findTop50ByOrderByCreatedAtDesc());
        return "runs";
    }

    @GetMapping("/portfolio")
    public String portfolio(Model model) {
        model.addAttribute("report", portfolioRiskService.latest().orElse(null));
        return "portfolio";
    }

    @GetMapping("/audit")
    public String audit(Model model) {
        model.addAttribute("records", auditService.recent());
        return "audit";
    }

    @GetMapping("/picks")
    public String picks(Model model) {
        var picks = convictionEngine.ranked();
        model.addAttribute("picks", picks);
        java.util.Map<String, DecisionService.DecisionView> verdicts = new java.util.LinkedHashMap<>();
        for (var p : picks) {
            verdicts.put(p.getSymbol(), decisionService.decide(p.getSymbol(), p.getName()));
        }
        model.addAttribute("verdicts", verdicts);
        return "picks";
    }

    @GetMapping("/market")
    public String market(Model model) {
        model.addAttribute("intel", marketIntelService.intel());
        return "market";
    }
}
