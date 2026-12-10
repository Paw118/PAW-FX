# Safety and validation checklist

## Before connecting to a real account

- [ ] Run the Node bridge behind HTTPS only.
- [ ] Replace the shared-token starter with per-user/per-terminal credentials.
- [ ] Restrict bridge access with firewall rules and rate limits.
- [ ] Confirm Android login/session handling; never publish a permanent API token in the APK.
- [ ] Compile both EAs in the correct MetaEditor version.
- [ ] Add the exact bridge HTTPS origin to MT4/MT5 WebRequest allow-list.
- [ ] Confirm terminal ID is unique for each running terminal.
- [ ] Verify broker symbol contract size, tick value, tick size, lot step, minimum lot, stop level, and execution rules.
- [ ] Verify the 0.5% risk estimate manually on every symbol and account currency.
- [ ] Test disconnections, duplicate commands, rejected orders, requotes, market closed, and insufficient margin.
- [ ] Forward-test on demo for an extended period.
- [ ] Add a daily loss limit, max drawdown circuit breaker, trading-hours filter, and news filter before considering live deployment.

## Important

The EA's `STOP` command prevents new entries; it does not close existing positions.
`CLOSE_ALL` is a separate destructive command and is limited to the EA magic number and current chart symbol.
The EA's lot formula is an estimate based on broker-provided tick values. It may be inaccurate for some CFDs, metals, indices, crypto, and cross-currency instruments. Validate with the broker and use minimum volume until verified.
