# PAW FX v0.3 Safety and Validation Checklist

## Before any live-account consideration

- [ ] Deploy the bridge behind HTTPS only; restrict network access with firewall rules.
- [ ] Replace the shared bearer-token starter with user login, per-terminal credentials, short-lived scoped Android tokens, rotation, and separate permissions.
- [ ] Store the server token only in the server environment; never compile it into a public APK.
- [ ] Protect and back up the SQLite database.
- [ ] Compile both EAs in the correct MT4/MT5 MetaEditor versions; compilation has not yet been verified by this repository workflow.
- [ ] Add the exact HTTPS bridge origin to each terminal WebRequest allow-list.
- [ ] Verify terminal IDs are unique and match the Android selector.
- [ ] Confirm broker symbol contract size, tick value, tick size, lot step, minimum lot, stop level, execution mode, and account currency.
- [ ] Independently verify the 0.5% lot-size calculation for every broker/instrument.
- [ ] Confirm server DAILY_LOSS_LIMIT_PCT and MAX_DRAWDOWN_PCT settings; defaults are 3% and 10%.
- [ ] Test server and EA risk locks using simulated/demo losses. Verify START and AUTO_ON are rejected while server-locked.
- [ ] Test RESET_RISK only after reviewing account history and current equity; it deliberately resets the risk baselines.
- [ ] Test EMERGENCY_STOP, including market closed, disconnected terminal, broker rejection, and multiple charts/symbols.
- [ ] Test command queue behavior during lost network, duplicate requests, and terminal restarts.
- [ ] Forward-test for an extended period on a demo account.

## Risk protection behavior

- The bridge records daily starting equity and a persistent high-water equity per terminal ID.
- The default daily loss lock is 3%; the default high-water drawdown lock is 10%.
- The EA also checks daily loss and drawdown locally. Its daily baseline rolls at the broker terminal's day boundary; its local high-water peak is initialized on EA start.
- A risk lock is latched until RESET_RISK is deliberately sent from the app. Reset establishes new server and EA equity baselines.
- Server and local checks use equity, including floating P/L. Broker execution, slippage, and gaps can still exceed configured thresholds.
- STOP only disarms new entries. EMERGENCY_STOP also attempts to close positions matching the EA magic number on the current chart symbol; it is best-effort, not guaranteed.

## Known limitations

The command queue currently marks commands as claimed when delivered; a dropped response can therefore lose a command. Do not rely on the app/bridge as the only emergency control. Keep the broker terminal accessible and protective SL/TP attached. The EA lot calculation depends on broker tick values and is not universally reliable across metals, indices, CFDs, crypto, and cross-currency pairs. No automated trading system guarantees profit.
