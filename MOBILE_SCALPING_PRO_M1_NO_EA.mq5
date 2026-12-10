//+------------------------------------------------------------------+
//| MOBILE SCALPING PRO M1 — XAUUSD ONLY                             |
//| CUSTOM INDICATOR. NOT AN EXPERT ADVISOR. NO TRADE EXECUTION.      |
//+------------------------------------------------------------------+
#property indicator_chart_window
#property indicator_buffers 4
#property indicator_plots   4
#property indicator_label1  "EMA 9"
#property indicator_type1   DRAW_LINE
#property indicator_color1  clrDeepSkyBlue
#property indicator_label2  "EMA 21"
#property indicator_type2   DRAW_LINE
#property indicator_color2  clrOrange
#property indicator_label3  "EMA 50"
#property indicator_type3   DRAW_LINE
#property indicator_color3  clrMediumPurple
#property indicator_label4  "EMA 200"
#property indicator_type4   DRAW_LINE
#property indicator_color4  clrSilver

input string InpAllowedSymbol = "XAUUSD";
input int    InpRSIPeriod = 14;
input int    InpFastEMA = 9;
input int    InpSlowEMA = 21;
input int    InpEMA50 = 50;
input int    InpEMA200 = 200;
input int    InpATRPeriod = 14;
input int    InpADXPeriod = 14;
input double InpSL_ATR = 1.5;
input double InpTP1_R = 1.0;
input double InpTP2_R = 1.5;
input double InpTP3_R = 2.0;

double E9[], E21[], E50[], E200[];
int h9, h21, h50, h200, hRsi, hMacd, hAdx, hAtr;
string signalText="WAIT", signalReason="Waiting for setup";
double entry=0, sl=0, tp1=0, tp2=0, tp3=0;
datetime lastBar=0;

int OnInit()
{
   if(_Period!=PERIOD_M1) Print("Attach to M1 timeframe for intended operation.");
   if(StringFind(_Symbol, InpAllowedSymbol)<0)
      Print("WARNING: This indicator is designed for XAUUSD only. Current symbol: ",_Symbol);

   SetIndexBuffer(0,E9,INDICATOR_DATA);
   SetIndexBuffer(1,E21,INDICATOR_DATA);
   SetIndexBuffer(2,E50,INDICATOR_DATA);
   SetIndexBuffer(3,E200,INDICATOR_DATA);
   ArraySetAsSeries(E9,true); ArraySetAsSeries(E21,true);
   ArraySetAsSeries(E50,true); ArraySetAsSeries(E200,true);

   h9=iMA(_Symbol,PERIOD_M1,InpFastEMA,0,MODE_EMA,PRICE_CLOSE);
   h21=iMA(_Symbol,PERIOD_M1,InpSlowEMA,0,MODE_EMA,PRICE_CLOSE);
   h50=iMA(_Symbol,PERIOD_M1,InpEMA50,0,MODE_EMA,PRICE_CLOSE);
   h200=iMA(_Symbol,PERIOD_M1,InpEMA200,0,MODE_EMA,PRICE_CLOSE);
   hRsi=iRSI(_Symbol,PERIOD_M1,InpRSIPeriod,PRICE_CLOSE);
   hMacd=iMACD(_Symbol,PERIOD_M1,12,26,9,PRICE_CLOSE);
   hAdx=iADX(_Symbol,PERIOD_M1,InpADXPeriod);
   hAtr=iATR(_Symbol,PERIOD_M1,InpATRPeriod);
   if(h9==INVALID_HANDLE || h21==INVALID_HANDLE || h50==INVALID_HANDLE ||
      h200==INVALID_HANDLE || hRsi==INVALID_HANDLE || hMacd==INVALID_HANDLE ||
      hAdx==INVALID_HANDLE || hAtr==INVALID_HANDLE) return INIT_FAILED;

   EventSetTimer(1);
   return INIT_SUCCEEDED;
}
void OnDeinit(const int reason)
{
   EventKillTimer();
   IndicatorRelease(h9); IndicatorRelease(h21); IndicatorRelease(h50);
   IndicatorRelease(h200); IndicatorRelease(hRsi); IndicatorRelease(hMacd);
   IndicatorRelease(hAdx); IndicatorRelease(hAtr);
}
int OnCalculate(const int rates_total,const int prev_calculated,
                const datetime &time[],const double &open[],const double &high[],
                const double &low[],const double &close[],const long &tick_volume[],
                const long &volume[],const int &spread[])
{
   if(rates_total<220) return 0;
   CopyBuffer(h9,0,0,rates_total,E9);
   CopyBuffer(h21,0,0,rates_total,E21);
   CopyBuffer(h50,0,0,rates_total,E50);
   CopyBuffer(h200,0,0,rates_total,E200);

   double rsi[3], macdMain[3], macdSig[3], adx[3], atr[3];
   if(CopyBuffer(hRsi,0,0,3,rsi)<3 || CopyBuffer(hMacd,0,0,3,macdMain)<3 ||
      CopyBuffer(hMacd,1,0,3,macdSig)<3 || CopyBuffer(hAdx,0,0,3,adx)<3 ||
      CopyBuffer(hAtr,0,0,3,atr)<3) return rates_total;

   // Signal is evaluated from the last completed candle (index 1).
   bool buy = E9[1]>E21[1] && E21[1]>E50[1] && close[1]>E200[1] &&
              rsi[1]>50 && macdMain[1]>macdSig[1] && adx[1]>=18;
   bool sell= E9[1]<E21[1] && E21[1]<E50[1] && close[1]<E200[1] &&
              rsi[1]<50 && macdMain[1]<macdSig[1] && adx[1]>=18;

   if(time[1]!=lastBar)
   {
      lastBar=time[1];
      signalText="WAIT"; signalReason="No confirmed setup";
      entry=sl=tp1=tp2=tp3=0;
      if(buy || sell)
      {
         double risk=atr[1]*InpSL_ATR;
         entry=close[1];
         if(buy) { signalText="BUY"; sl=entry-risk; }
         else    { signalText="SELL"; sl=entry+risk; }
         double oneR=MathAbs(entry-sl);
         if(buy) { tp1=entry+oneR*InpTP1_R; tp2=entry+oneR*InpTP2_R; tp3=entry+oneR*InpTP3_R; }
         else    { tp1=entry-oneR*InpTP1_R; tp2=entry-oneR*InpTP2_R; tp3=entry-oneR*InpTP3_R; }
         signalReason="EMA + RSI + MACD + ADX confirmation";
      }
   }
   return rates_total;
}
void OnTimer()
{
   if(StringFind(_Symbol,InpAllowedSymbol)<0 || _Period!=PERIOD_M1) return;
   MqlRates rates[60];
   ArraySetAsSeries(rates,true);
   int n=CopyRates(_Symbol,PERIOD_M1,0,60,rates);
   if(n<5) return;

   double rsi[1], macd[1], adx[1], atr[1];
   if(CopyBuffer(hRsi,0,1,1,rsi)<1 || CopyBuffer(hMacd,0,1,1,macd)<1 ||
      CopyBuffer(hAdx,0,1,1,adx)<1 || CopyBuffer(hAtr,0,1,1,atr)<1) return;

   string bars="[";
   for(int i=n-1;i>=0;i--)
   {
      if(i<n-1) bars+=",";
      bars+=StringFormat("{""t"":%I64d,""o"":%.5f,""h"":%.5f,""l"":%.5f,""c"":%.5f}",
                         (long)rates[i].time,rates[i].open,rates[i].high,rates[i].low,rates[i].close);
   }
   bars+="]";
   string json=StringFormat(
      "{""symbol"":""XAUUSD"",""timeframe"":""M1"",""status"":""CONNECTED"",""signal"":""%s"",""reason"":""%s"",""entry"":%.5f,""sl"":%.5f,""tp1"":%.5f,""tp2"":%.5f,""tp3"":%.5f,""rsi"":%.2f,""macd"":%.5f,""adx"":%.2f,""atr"":%.5f,""ema9"":%.5f,""ema21"":%.5f,""ema50"":%.5f,""ema200"":%.5f,""bars"":%s}",
      signalText,signalReason,entry,sl,tp1,tp2,tp3,rsi[0],macd[0],adx[0],atr[0],
      E9[1],E21[1],E50[1],E200[1],bars);

   int f=FileOpen("MOBILE_SCALPING_PRO_M1/mt5_signal.json",
                  FILE_WRITE|FILE_TXT|FILE_COMMON|FILE_ANSI);
   if(f!=INVALID_HANDLE) { FileWriteString(f,json); FileClose(f); }
}
