//+------------------------------------------------------------------+
//|                                                   PAW_FX_MT5.mq5 |
//| PAW FX - MT5 Demo connection foundation (monitor-only)           |
//| IMPORTANT: This build does NOT place, modify, or close orders.    |
//+------------------------------------------------------------------+
#property strict
#property version   "1.00"
#property description "PAW FX MT5 monitor-only foundation for XAUUSD M1. No trade execution."

input string InpRequiredSymbolPrefix = "XAUUSD";
input ENUM_TIMEFRAMES InpRequiredTimeframe = PERIOD_M1;
input int InpStatusRefreshSeconds = 5;

bool g_chart_valid = false;

int OnInit()
{
   if(InpStatusRefreshSeconds < 1)
   {
      Print("PAW FX: Status refresh must be at least 1 second.");
      return INIT_PARAMETERS_INCORRECT;
   }

   g_chart_valid = (StringFind(_Symbol, InpRequiredSymbolPrefix) == 0 &&
                    (ENUM_TIMEFRAMES)_Period == InpRequiredTimeframe);

   EventSetTimer(InpStatusRefreshSeconds);
   UpdateStatus();

   if(!g_chart_valid)
      Print("PAW FX WARNING: Attach this EA to the broker's XAUUSD M1 chart. Current chart: ",
            _Symbol, " / ", EnumToString((ENUM_TIMEFRAMES)_Period));
   else
      Print("PAW FX: Monitor-only EA initialized on ", _Symbol, " M1.");

   Print("PAW FX SAFETY: Trading functions are intentionally disabled in this build.");
   return INIT_SUCCEEDED;
}

void OnDeinit(const int reason)
{
   EventKillTimer();
   Comment("");
   Print("PAW FX: EA stopped. Reason code: ", reason);
}

void OnTick()
{
   // Deliberately monitor-only. No trade requests are sent from OnTick.
}

void OnTimer()
{
   g_chart_valid = (StringFind(_Symbol, InpRequiredSymbolPrefix) == 0 &&
                    (ENUM_TIMEFRAMES)_Period == InpRequiredTimeframe);
   UpdateStatus();
}

void UpdateStatus()
{
   string chart_state = g_chart_valid ? "READY" : "WRONG CHART";
   string trade_state = "DISABLED - MONITOR ONLY";

   string panel =
      "PAW FX | MT5 DEMO\n"
      "Symbol: " + _Symbol + "\n" +
      "Timeframe: " + EnumToString((ENUM_TIMEFRAMES)_Period) + "\n" +
      "Chart check: " + chart_state + "\n" +
      "Trading: " + trade_state + "\n" +
      "Server bridge: NOT CONFIGURED";

   Comment(panel);
}
