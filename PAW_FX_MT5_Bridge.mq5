#property strict
#property version "0.30"
#property description "PAW FX MT5 Bridge - EMA/RSI/ATR with risk protection"

#include <Trade/Trade.mqh>
input string InpBridgeUrl = "https://YOUR-BRIDGE-HOST";
input string InpApiToken = "CHANGE_THIS_TOKEN";
input string InpTerminalId = "PAWFX-MT5-01";
input long   InpMagic = 60412026;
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
input double InpDailyLossLimitPct = 3.0;
input double InpMaxDrawdownPct = 10.0;
input bool   InpStartArmed = false;
input bool   InpStartAuto = false;

CTrade tradeExec;
bool g_armed=false,g_auto=false,g_riskLocked=false;
double g_dayStartEquity=0,g_peakEquity=0;
int g_dayKey=0;
datetime g_lastBar=0,g_lastPoll=0,g_lastHeartbeat=0;
int hFast=INVALID_HANDLE,hSlow=INVALID_HANDLE,hRsi=INVALID_HANDLE,hAtr=INVALID_HANDLE;

string Headers(){ return "Authorization: Bearer "+InpApiToken+"\r\nContent-Type: application/json\r\n"; }
bool Http(string method,string url,string body,string &response){
   char data[],result[]; string rh;
   StringToCharArray(body,data,0,WHOLE_ARRAY,CP_UTF8);
   if(StringLen(body)==0) ArrayResize(data,0);
   ResetLastError();
   int code=WebRequest(method,url,Headers(),7000,data,result,rh);
   if(code==-1){ Print("WebRequest error ",GetLastError(),". Add bridge origin to MT5 WebRequest allow-list."); return false; }
   response=CharArrayToString(result,0,-1,CP_UTF8);
   return code>=200 && code<300;
}
bool Buf(int handle,int shift,double &v){
   double a[]; ArraySetAsSeries(a,true);
   if(CopyBuffer(handle,0,shift,1,a)!=1) return false;
   v=a[0]; return true;
}
double NormalizeLots(double lots){
   double minv=SymbolInfoDouble(_Symbol,SYMBOL_VOLUME_MIN);
   double maxv=SymbolInfoDouble(_Symbol,SYMBOL_VOLUME_MAX);
   double step=SymbolInfoDouble(_Symbol,SYMBOL_VOLUME_STEP);
   if(step<=0) return 0;
   lots=MathFloor(lots/step)*step;
   if(lots<minv) return 0;
   lots=MathMin(maxv,lots);
   int digits=0; double scaled=step;
   while(digits<8 && MathAbs(scaled-MathRound(scaled))>1e-8){scaled*=10.0;digits++;}
   return NormalizeDouble(lots,digits);
}
double LotsForRisk(double stopDist){
   double tickVal=SymbolInfoDouble(_Symbol,SYMBOL_TRADE_TICK_VALUE_LOSS);
   if(tickVal<=0) tickVal=SymbolInfoDouble(_Symbol,SYMBOL_TRADE_TICK_VALUE);
   double tickSize=SymbolInfoDouble(_Symbol,SYMBOL_TRADE_TICK_SIZE);
   if(stopDist<=0||tickVal<=0||tickSize<=0) return 0;
   double risk=AccountInfoDouble(ACCOUNT_EQUITY)*InpRiskPercent/100.0;
   return NormalizeLots(risk/((stopDist/tickSize)*tickVal));
}
bool HasOurPosition(){
   for(int i=PositionsTotal()-1;i>=0;i--){
      ulong t=PositionGetTicket(i);
      if(t>0 && PositionGetString(POSITION_SYMBOL)==_Symbol && PositionGetInteger(POSITION_MAGIC)==InpMagic) return true;
   }
   return false;
}
int CountOurPositions(){
   int n=0;
   for(int i=PositionsTotal()-1;i>=0;i--){
      ulong t=PositionGetTicket(i);
      if(t>0 && PositionGetString(POSITION_SYMBOL)==_Symbol && PositionGetInteger(POSITION_MAGIC)==InpMagic) n++;
   }
   return n;
}
void CloseOurPositions(){
   for(int i=PositionsTotal()-1;i>=0;i--){
      ulong t=PositionGetTicket(i);
      if(t>0 && PositionGetString(POSITION_SYMBOL)==_Symbol && PositionGetInteger(POSITION_MAGIC)==InpMagic)
         if(!tradeExec.PositionClose(t)) Print("Close failed: ",tradeExec.ResultRetcodeDescription());
   }
}
void UpdateLocalRisk(){
   double eq=AccountInfoDouble(ACCOUNT_EQUITY);
   MqlDateTime dt; TimeToStruct(TimeCurrent(),dt);
   int key=dt.year*1000+dt.day_of_year;
   if(g_dayKey!=key){g_dayKey=key;g_dayStartEquity=eq;}
   if(g_peakEquity<=0||eq>g_peakEquity) g_peakEquity=eq;
   if(g_dayStartEquity>0&&(g_dayStartEquity-eq)/g_dayStartEquity*100.0>=InpDailyLossLimitPct) g_riskLocked=true;
   if(g_peakEquity>0&&(g_peakEquity-eq)/g_peakEquity*100.0>=InpMaxDrawdownPct) g_riskLocked=true;
   if(g_riskLocked){g_armed=false;g_auto=false;}
}
void Heartbeat(){
   UpdateLocalRisk();
   string body=StringFormat("{\"terminalId\":\"%s\",\"platform\":\"MT5\",\"account\":\"%I64d\",\"status\":{\"symbol\":\"%s\",\"balance\":%.2f,\"equity\":%.2f,\"armed\":%s,\"auto\":%s,\"positions\":%d,\"riskLocked\":%s}}",
      InpTerminalId,AccountInfoInteger(ACCOUNT_LOGIN),_Symbol,
      AccountInfoDouble(ACCOUNT_BALANCE),AccountInfoDouble(ACCOUNT_EQUITY),
      g_armed?"true":"false",g_auto?"true":"false",CountOurPositions(),g_riskLocked?"true":"false");
   string r;
   Http("POST",InpBridgeUrl+"/api/terminal/heartbeat",body,r);
}
void PollCommands(){
   string r;
   if(!Http("GET",InpBridgeUrl+"/api/terminal/"+InpTerminalId+"/commands","",r)) return;
   if(StringFind(r,"\"riskLocked\":true")>=0) g_riskLocked=true;
   UpdateLocalRisk();
   if(StringFind(r,"\"command\":\"START\"")>=0 && !g_riskLocked) g_armed=true;
   if(StringFind(r,"\"command\":\"STOP\"")>=0) g_armed=false;
   if(StringFind(r,"\"command\":\"AUTO_ON\"")>=0 && !g_riskLocked) g_auto=true;
   if(StringFind(r,"\"command\":\"AUTO_OFF\"")>=0) g_auto=false;
   if(StringFind(r,"\"command\":\"CLOSE_ALL\"")>=0) CloseOurPositions();
   if(StringFind(r,"\"command\":\"EMERGENCY_STOP\"")>=0){g_armed=false;g_auto=false;CloseOurPositions();}
   if(StringFind(r,"\"command\":\"RESET_RISK\"")>=0){
      g_riskLocked=false;
      g_dayStartEquity=AccountInfoDouble(ACCOUNT_EQUITY);
      g_peakEquity=g_dayStartEquity;
      MqlDateTime resetDt; TimeToStruct(TimeCurrent(),resetDt);
      g_dayKey=resetDt.year*1000+resetDt.day_of_year;
   }
   if(g_riskLocked){g_armed=false;g_auto=false;}
}
void CheckSignal(){
   UpdateLocalRisk();
   if(g_riskLocked||!g_armed||!g_auto||!TerminalInfoInteger(TERMINAL_TRADE_ALLOWED)||
      !MQLInfoInteger(MQL_TRADE_ALLOWED)||HasOurPosition()) return;
   MqlTick tick; if(!SymbolInfoTick(_Symbol,tick)) return;
   if((tick.ask-tick.bid)/_Point>InpMaxSpreadPoints) return;
   datetime bt=iTime(_Symbol,_Period,0);
   if(bt==g_lastBar) return;
   g_lastBar=bt;
   double f1,f2,s1,s2,rsi,atr;
   if(!Buf(hFast,1,f1)||!Buf(hFast,2,f2)||!Buf(hSlow,1,s1)||!Buf(hSlow,2,s2)||
      !Buf(hRsi,1,rsi)||!Buf(hAtr,1,atr)||atr<=0) return;
   bool buy=(f2<=s2&&f1>s1&&rsi>=InpBuyRSIMin);
   bool sell=(f2>=s2&&f1<s1&&rsi<=InpSellRSIMax);
   if(!buy&&!sell) return;
   double slDist=atr*InpSL_ATR,tpDist=slDist*InpTP_R,lots=LotsForRisk(slDist);
   if(lots<=0) return;
   int stops=(int)SymbolInfoInteger(_Symbol,SYMBOL_TRADE_STOPS_LEVEL);
   if(slDist<stops*_Point||tpDist<stops*_Point){Print("SL/TP below broker minimum stop distance");return;}
   tradeExec.SetExpertMagicNumber(InpMagic);
   bool ok=false;
   if(buy) ok=tradeExec.Buy(lots,_Symbol,0,NormalizeDouble(tick.ask-slDist,_Digits),NormalizeDouble(tick.ask+tpDist,_Digits),"PAW FX Scalping");
   if(sell) ok=tradeExec.Sell(lots,_Symbol,0,NormalizeDouble(tick.bid+slDist,_Digits),NormalizeDouble(tick.bid-tpDist,_Digits),"PAW FX Scalping");
   if(!ok) Print("Trade failed: ",tradeExec.ResultRetcodeDescription());
}
int OnInit(){
   if(InpRiskPercent<=0||InpRiskPercent>5||InpDailyLossLimitPct<=0||InpMaxDrawdownPct<=0) return INIT_PARAMETERS_INCORRECT;
   g_armed=InpStartArmed; g_auto=InpStartAuto;
   g_dayStartEquity=AccountInfoDouble(ACCOUNT_EQUITY); g_peakEquity=g_dayStartEquity;
   MqlDateTime initDt; TimeToStruct(TimeCurrent(),initDt); g_dayKey=initDt.year*1000+initDt.day_of_year;
   hFast=iMA(_Symbol,_Period,InpFastEMA,0,MODE_EMA,PRICE_CLOSE);
   hSlow=iMA(_Symbol,_Period,InpSlowEMA,0,MODE_EMA,PRICE_CLOSE);
   hRsi=iRSI(_Symbol,_Period,InpRSIPeriod,PRICE_CLOSE);
   hAtr=iATR(_Symbol,_Period,InpATRPeriod);
   if(hFast==INVALID_HANDLE||hSlow==INVALID_HANDLE||hRsi==INVALID_HANDLE||hAtr==INVALID_HANDLE) return INIT_FAILED;
   tradeExec.SetExpertMagicNumber(InpMagic);
   EventSetTimer(5);
   Print("PAW FX MT5 Bridge v0.30 initialized. Demo test first.");
   return INIT_SUCCEEDED;
}
void OnDeinit(const int reason){
   EventKillTimer();
   IndicatorRelease(hFast); IndicatorRelease(hSlow); IndicatorRelease(hRsi); IndicatorRelease(hAtr);
}
void OnTimer(){
   UpdateLocalRisk();
   if(TimeCurrent()-g_lastPoll>=5){PollCommands();g_lastPoll=TimeCurrent();}
   if(TimeCurrent()-g_lastHeartbeat>=15){Heartbeat();g_lastHeartbeat=TimeCurrent();}
}
void OnTick(){CheckSignal();}
