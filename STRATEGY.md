# PAW FX AI Scalping — Strategy v0.1

Despite the product name, this starter uses deterministic indicator rules, not a trained AI model.

- Signal timeframe: chart timeframe (recommended initial demo testing M5).
- EMA fast: 5; EMA slow: 20.
- Buy: previous closed bar has EMA5 cross above EMA20 and RSI(14) >= 52.
- Sell: previous closed bar has EMA5 cross below EMA20 and RSI(14) <= 48.
- Stop distance: ATR(14) x 1.5.
- Take-profit distance: stop distance x 1.5 (1.5R).
- Risk budget: 0.5% of equity per entry.
- One open EA position per symbol.
- Spread filter: 35 points by default; broker-specific tuning required.
- No martingale, grid, averaging down, or recovery multiplier.

This is a baseline for engineering validation, not a claim of profitability.
