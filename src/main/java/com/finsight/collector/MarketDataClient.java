package com.finsight.collector;

import java.util.List;

/** Source of market data for the Data Collector agent. */
public interface MarketDataClient {

    /** A live quote for the symbol. */
    Quote fetchQuote(String symbol);

    /** Recent news headlines for context/sentiment. */
    List<String> fetchHeadlines(String symbol, String companyName);
}
