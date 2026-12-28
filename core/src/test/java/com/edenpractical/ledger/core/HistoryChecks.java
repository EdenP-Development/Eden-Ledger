package com.edenpractical.ledger.core;
import java.time.*;
import java.util.*;
import static com.edenpractical.ledger.core.Ledger.*;
public class HistoryChecks {
    static LocalDate d(String s){return LocalDate.parse(s);}
    static void eq(Object a,Object b){if(!Objects.equals(a,b))throw new AssertionError(a+" != "+b);}
    static void bad(Runnable r){try{r.run();}catch(IllegalArgumentException ex){return;}throw new AssertionError("Expected rejection");}
    public static void main(String[] args){
        Entry utility=new Entry("utility","Synthetic utility",d("2027-01-30"),10000,Direction.EXPENSE,Repeat.MONTHLY,true);
        Entry income=new Entry("pay","Synthetic income",d("2027-01-07"),50000,Direction.INCOME,Repeat.MONTHLY,true);
        HistoricalPayment one=new HistoricalPayment("fixture-a","utility",d("2026-10-30"),15000);
        HistoricalPayment two=new HistoricalPayment("fixture-b","utility",d("2026-11-20"),13000);
        Plan prior=new Plan(d("2026-12-28"),100000L,List.of(utility,income));
        Plan withHistory=new Plan(prior.openingDate,prior.openingCents,prior.entries,List.of(),List.of(one,two));
        Forecast baseline=forecast(prior,YearMonth.of(2027,1)),after=forecast(withHistory,YearMonth.of(2027,1));
        eq(after.closing,baseline.closing);eq(after.expenses,baseline.expenses);
        eq(events(withHistory,d("2026-10-01"),d("2026-11-30")).size(),0);
        List<PaymentMonth> graph=paymentHistory(withHistory,utility.id,YearMonth.of(2026,12),3);
        eq(graph.get(0).cents,15000L);eq(graph.get(1).cents,13000L);eq(graph.get(2).cents,null);
        FinancialReport.Snapshot report=FinancialReport.build(withHistory,YearMonth.of(2026,10),YearMonth.of(2026,12),d("2026-12-28"),true);
        eq(report.months.get(0).recordedExpenses,15000L);eq(report.months.get(0).recordedExpenseCount,1);
        eq(report.months.get(0).plannedExpenses,0L);eq(report.months.get(0).projectedClosing,null);
        eq(report.details.size(),2);eq(report.details.get(0).kind,"historical-payment");
        bad(()->new Plan(prior.openingDate,prior.openingCents,prior.entries,List.of(),List.of(one,one)));
        bad(()->new Plan(prior.openingDate,prior.openingCents,prior.entries,List.of(),List.of(one,new HistoricalPayment("different","utility",one.date,one.cents))));
        bad(()->new Plan(d("2026-10-30"),100000L,prior.entries,List.of(),List.of(one)));
        bad(()->new Plan(prior.openingDate,prior.openingCents,prior.entries,List.of(),List.of(new HistoricalPayment("late","utility",prior.openingDate,10))));
        bad(()->new Plan(prior.openingDate,prior.openingCents,prior.entries,List.of(),List.of(new HistoricalPayment("income","pay",one.date,10))));
        bad(()->new Plan(prior.openingDate,prior.openingCents,prior.entries,List.of(),List.of(new HistoricalPayment("orphan","unknown",one.date,10))));
        Adjustment early=new Adjustment("utility",utility.date,utility.date,10000,false,false,List.of(new Payment("early",one.date,1000)));
        bad(()->new Plan(prior.openingDate,prior.openingCents,prior.entries,List.of(early),List.of(new HistoricalPayment("overlap","utility",one.date,1000))));
        System.out.println("Historical import checks passed");
    }
}
