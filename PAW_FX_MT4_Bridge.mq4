#property strict
#property version   "0.30"
#property description "PAW FX MT4 Bridge - EMA/RSI/ATR with risk protection"

input string InpBridgeUrl = "https://YOUR-BRIDGE-HOST";
input string InpApiToken = "CHANGE_THIS_TOKEN";
input string InpTerminalId = "PAWFX-MT4-01";
input int    InpMagic = 60412026;
input double InpRiskPercent = 0.5;
input int    InpFastEMA = 5;
input int    InpSlowEMA = 20;
input int    InpRSIPeriod = 14;
input double InpBuyRSIMin = 52.0;
input double InpSellRSIMax = 48.0;
input int    InpATRPeriod = 14;
input double InpSL_ATR = 1.5;
input double InpTP_R = 1.5;
input int    InpMaxSpreadPoints = 35;
input int    InpSlippage = 5;
input double InpDailyLossLimitPct = 3.0;
input double InpMaxDrawdownPct = 10.0;
input bool   InpStartArmed = false;
input bool   InpStartAuto = false;

bool g_armed=false, g_auto=false, g_riskLocked=false;
double g_dayStartEquity=0, g_peakEquity=0;
int g_dayKey=0;
datetime g_lastBar=0, g_lastPoll=0, g_lastHeartbeat=0;

string Url(string path) { return InpBridgeUrl + path; }
string Headers() { return "Authorization: Bearer " + InpApiToken + "\r\nContent-Type: application/json\r\n"; }

bool Http(string method,string url,string body,string &response) {
   char data[], result[];
   string resultHeaders;
   StringToCharArray(body,data,0,WHOLE_ARRAY,CP_UTF8);
   if(StringLen(body)==0) ArrayResize(data,0);
   ResetLastError();
   int code=WebRequest(method,url,Headers(),7000,data,result,resultHeaders);
   if(code==-1) { Print("WebRequest error ",GetLastError(),". Add bridge origin to MT4 WebRequest allow-list."); return false; }
   response=CharArrayToString(result,0,-1,CP_UTF8);
   return (code>=200 && code<300);
}

int CountOpen() {
   int n=0;
   for(int i=OrdersTotal()-1;i>=0;i--)
      if(OrderSelect(i,SELECT_BY_POS,MODE_TRADES))
         if(OrderSymbol()==Symbol() && OrderMagicNumber()==InpMagic) n++;
   return n;
}

void CloseMagicPositions() {
   for(int i=OrdersTotal()-1;i>=0;i--)
      if(OrderSelect(i,SELECT_BY_POS,MODE_TRADES))
         if(OrderSymbol()==Symbol() && OrderMagicNumber()==InpMagic) {
            bool ok=false;
            if(OrderType()==OP_BUY) ok=OrderClose(OrderTicket(),OrderLots(),Bid,InpSlippage,clrRed);
            if(OrderType()==OP_SELL) ok=OrderClose(OrderTicket(),OrderLots(),Ask,InpSlippage,clrRed);
            if(!ok) Print("Close failed ticket ",OrderTicket()," err ",GetLastError());
         }
}

void UpdateLocalRisk() {
   double eq=AccountEquity();
   int key=TimeYear(TimeCurrent())*1000+TimeDayOfYear(TimeCurrent());
   if(g_dayKey!=key) { g_dayKey=key; g_dayStartEquity=eq; }
   if(g_peakEquity<=0 || eq>g_peakEquity) g_peakEquity=eq;
   if(g_dayStartEquity>0 && (g_dayStartEquity-eq)/g_dayStartEquity*100.0>=InpDailyLossLimitPct) g_riskLocked=true;
   if(g_peakEquity>0 && (g_peakEquity-eq)/g_peakEquity*100.0>=InpMaxDrawdownPct) g_riskLocked=true;
   if(g_riskLocked) { g_armed=false; g_auto=false; }
}

void Heartbeat() {
   UpdateLocalRisk();
   string body=StringFormat("{\"terminalId\":\"%s\",\"platform\":\"MT4\",\"account\":\"%d\",\"status\":{\"symbol\":\"%s\",\"balance\":%.2f,\"equity\":%.2f,\"armed\":%s,\"auto\":%s,\"positions\":%d,\"riskLocked\":%s}}",
      InpTerminalId,AccountNumber(),Symbol(),AccountBalance(),AccountEquity(),
      g_armed?"true":"false",g_auto?"true":"false",CountOpen(),g_riskLocked?"true":"false");
   string r;
   Http("POST",Url("/api/terminal/heartbeat"),body,r);
}

void PollCommands() {
   string r;
   if(!Http("GET",Url("/api/terminal/"+InpTerminalId+"/commands"),"",r)) return;
   if(StringFind(r,"\"riskLocked\":true")>=0) g_riskLocked=true;
   UpdateLocalRisk();
   string cmds[]={"START","STOP","AUTO_ON","AUTO_OFF","CLOSE_ALL","EMERGENCY_STOP","RESET_RISK"};
   for(int i=0;i<ArraySize(cmds);i++) {
      if(StringFind(r,"\"command\":\""+cmds[i]+"\"")>=0) {
         if(cmds[i]=="START" && !g_riskLocked) g_armed=true;
         if(cmds[i]=="STOP") g_armed=false;
         if(cmds[i]=="AUTO_ON" && !g_riskLocked) g_auto=true;
         if(cmds[i]=="AUTO_OFF") g_auto=false;
         if(cmds[i]=="CLOSE_ALL") CloseMagicPositions();
         if(cmds[i]=="EMERGENCY_STOP") { g_armed=false; g_auto=false; CloseMagicPositions(); }\n         if(cmds[i]=="RESET_RISK") { g_riskLocked=false; g_dayStartEquity=AccountEquity(); g_peakEquity=AccountEquity(); g_dayKey=TimeYear(TimeCurrent())*1000+TimeDayOfYear(TimeCurrent()); }
      }
   }
   if(g_riskLocked) { g_armed=false; g_auto=false; }
}

double LotsForRisk(double stopDistancePrice) {
   if(stopDistancePrice<=0) return 0;
   double riskMoney=AccountEquity()*InpRiskPercent/100.0;
   double tickValue=MarketInfo(Symbol(),MODE_TICKVALUE);
   double tickSize=MarketInfo(Symbol(),MODE_TICKSIZE)*Point;
   double step=MarketInfo(Symbol(),MODE_LOTSTEP);
   if(tickValue<=0 || tickSize<=0 || step<=0) return 0;
   double lossPerLot=(stopDistancePrice/tickSize)*tickValue;
   if(lossPerLot<=0) return 0;
   double lots=MathFloor((riskMoney/lossPerLot)/step)*step;
   double minLot=MarketInfo(Symbol(),MODE_MINLOT), maxLot=MarketInfo(Symbol(),MODE_MAXLOT);
   if(lots<minLot) return 0;
   lots=MathMin(maxLot,lots);
   int lotDigits=2;
   if(step>=1.0) lotDigits=0;
   else if(step>=0.1) lotDigits=1;
   else if(step>=0.01) lotDigits=2;
   else if(step>=0.001) lotDigits=3;
   else lotDigits=4;
   return NormalizeDouble(lots,lotDigits);
}

void CheckSignal() {
   UpdateLocalRisk();
   if(g_riskLocked || !g_armed || !g_auto || !IsTradeAllowed() || CountOpen()>0) return;
   if((Ask-Bid)/Point>InpMaxSpreadPoints) return;
   datetime bar=iTime(Symbol(),Period(),0);
   if(bar==g_lastBar) return;
   g_lastBar=bar;
   double f1=iMA(NULL,0,InpFastEMA,0,MODE_EMA,PRICE_CLOSE,1);
   double f2=iMA(NULL,0,InpFastEMA,0,MODE_EMA,PRICE_CLOSE,2);
   double s1=iMA(NULL,0,InpSlowEMA,0,MODE_EMA,PRICE_CLOSE,1);
   double s2=iMA(NULL,0,InpSlowEMA,0,MODE_EMA,PRICE_CLOSE,2);
   double rsi=iRSI(NULL,0,InpRSIPeriod,PRICE_CLOSE,1);
   double atr=iATR(NULL,0,InpATRPeriod,1);
   if(atr<=0) return;
   bool buy=(f2<=s2 && f1>s1 && rsi>=InpBuyRSIMin);
   bool sell=(f2>=s2 && f1<s1 && rsi<=InpSellRSIMax);
   if(!buy && !sell) return;
   double slDist=atr*InpSL_ATR, tpDist=slDist*InpTP_R;
   double lots=LotsForRisk(slDist);
   if(lots<=0) return;
   int ticket=-1;
   double sl=0,tp=0;
   if(buy) {
      sl=NormalizeDouble(Ask-slDist,Digits); tp=NormalizeDouble(Ask+tpDist,Digits);
      ticket=OrderSend(Symbol(),OP_BUY,lots,Ask,InpSlippage,sl,tp,"PAW FX Scalping",InpMagic,0,clrLime);
   }
   if(sell) {
      sl=NormalizeDouble(Bid+slDist,Digits); tp=NormalizeDouble(Bid-tpDist,Digits);
      ticket=OrderSend(Symbol(),OP_SELL,lots,Bid,InpSlippage,sl,tp,"PAW FX Scalping",InpMagic,0,clrTomato);
   }
   if(ticket<0) Print("OrderSend failed ",GetLastError());
}

int OnInit() {
   if(InpRiskPercent<=0 || InpRiskPercent>5 || InpDailyLossLimitPct<=0 || InpMaxDrawdownPct<=0) return INIT_PARAMETERS_INCORRECT;
   g_armed=InpStartArmed; g_auto=InpStartAuto;
   g_dayStartEquity=AccountEquity(); g_peakEquity=AccountEquity();
   g_dayKey=TimeYear(TimeCurrent())*1000+TimeDayOfYear(TimeCurrent());
   EventSetTimer(5);
   Print("PAW FX MT4 Bridge v0.30 initialized. Demo test first.");
   return INIT_SUCCEEDED;
}
void OnDeinit(const int reason) { EventKillTimer(); }
void OnTimer() {
   UpdateLocalRisk();
   if(TimeCurrent()-g_lastPoll>=5) { PollCommands(); g_lastPoll=TimeCurrent(); }
   if(TimeCurrent()-g_lastHeartbeat>=15) { Heartbeat(); g_lastHeartbeat=TimeCurrent(); }
}
void OnTick() { CheckSignal(); }
