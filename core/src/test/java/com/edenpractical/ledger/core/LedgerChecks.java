package com.edenpractical.ledger.core;
import java.time.*;
import java.util.*;
import static com.edenpractical.ledger.core.Ledger.*;

/** Same checks run locally without dependencies and in CI through JUnit. */
public final class LedgerChecks {
    static LocalDate d(String s){return LocalDate.parse(s);}
    static Entry e(String id,String day,long cents,Direction direction,Repeat repeat){return new Entry(id,id,d(day),cents,direction,repeat,true);}
    static void eq(Object a,Object b){if(!Objects.equals(a,b))throw new AssertionError(a+" != "+b);}
    static void bad(Runnable r){try{r.run();}catch(IllegalArgumentException expected){return;}throw new AssertionError("Expected invalid input");}
    public static void run(){
        Entry monthly=e("bill","2024-01-31",100,Direction.EXPENSE,Repeat.MONTHLY);
        eq(events(List.of(monthly),d("2024-02-01"),d("2024-04-30")).stream().map(x->x.date.toString()).toList(),List.of("2024-02-29","2024-03-31","2024-04-30"));
        eq(events(List.of(monthly),d("2025-02-01"),d("2025-02-28")).get(0).date,d("2025-02-28"));
        Entry annual=e("annual","2024-02-29",100,Direction.EXPENSE,Repeat.ANNUAL);
        eq(events(List.of(annual),d("2025-01-01"),d("2025-12-31")).get(0).date,d("2025-02-28"));
        Entry weekly=e("pay","2026-01-01",1000,Direction.INCOME,Repeat.WEEKLY);
        eq(events(List.of(weekly),d("2026-01-01"),d("2026-01-31")).size(),5);
        eq(events(List.of(weekly),d("2026-02-01"),d("2026-02-28")).size(),4);
        Entry biweekly=e("biweekly","2026-01-01",1000,Direction.INCOME,Repeat.BIWEEKLY);
        eq(events(List.of(biweekly),d("2026-01-01"),d("2026-01-31")).size(),3);
        Entry bill=e("bill","2026-01-01",1200,Direction.EXPENSE,Repeat.ONCE);
        Forecast jan=forecast(new Plan(d("2026-01-01"),500L,List.of(bill,weekly)),YearMonth.of(2026,1));
        eq(jan.income,5000L);eq(jan.expenses,1200L);eq(jan.lowest,-700L);eq(jan.firstShortfall,d("2026-01-01"));eq(jan.closing,4300L);
        eq(jan.lines.get(0).event.entry.direction,Direction.EXPENSE);
        Forecast feb=forecast(new Plan(d("2026-01-01"),500L,List.of(bill,weekly)),YearMonth.of(2026,2));
        eq(feb.opening,4300L);eq(feb.closing,8300L);
        Forecast unknown=forecast(new Plan(d("2026-01-01"),null,List.of(bill,weekly)),YearMonth.of(2026,1));
        eq(unknown.closing,null);eq(unknown.firstShortfall,null);eq(unknown.income,5000L);
        Forecast mid=forecast(new Plan(d("2026-01-01"),500L,List.of(bill,weekly)),YearMonth.of(2025,12));
        eq(mid.closing,null);
        Entry a=e("a","2026-01-10",100,Direction.EXPENSE,Repeat.ONCE);
        Entry b=e("b","2026-01-10",200,Direction.INCOME,Repeat.ONCE);
        Forecast midAnchor=forecast(new Plan(d("2026-01-10"),50L,List.of(a,b,bill)),YearMonth.of(2026,1));
        eq(midAnchor.lines.get(0).balance,null);eq(midAnchor.lines.get(1).balance,-50L);eq(midAnchor.closing,150L);
        eq(midAnchor.lowest,-50L);eq(midAnchor.firstShortfall,d("2026-01-10"));
        eq(forecast(new Plan(d("2026-01-15"),42L,List.of()),YearMonth.of(2026,1)).closing,42L);
        bad(()->new Plan(d("2026-01-01"),0L,List.of(bill,bill)));
        bad(()->e("bad","2026-01-01",-1,Direction.EXPENSE,Repeat.ONCE));
        bad(()->e("bad","2026-01-01",MAX_CENTS+1,Direction.EXPENSE,Repeat.ONCE));
        bad(()->e("bad","1900-01-01",1,Direction.EXPENSE,Repeat.ONCE));
        List<PayPeriod> periods=payPeriods(jan,YearMonth.of(2026,1));
        eq(periods.size(),6);
        eq(periods.get(0).startsWithPayday,false);
        eq(periods.get(0).expenses,1200L);eq(periods.get(0).closing,-700L);
        eq(periods.get(0).nextPayday,d("2026-01-01"));
        eq(periods.get(1).opening,-700L);eq(periods.get(1).income,1000L);
        eq(periods.get(5).closing,jan.closing);
        eq(periods.get(5).end,d("2026-01-31"));eq(periods.get(5).nextPayday,null);
        Entry second=e("other","2026-01-01",200,Direction.INCOME,Repeat.ONCE);
        Forecast starting=forecast(new Plan(d("2026-01-01"),50L,List.of(weekly,second)),YearMonth.of(2026,1));
        List<PayPeriod> coalesced=payPeriods(starting,YearMonth.of(2026,1));
        eq(coalesced.size(),5);eq(coalesced.get(0).income,1200L);
        Forecast blank=forecast(new Plan(d("2026-01-01"),null,List.of()),YearMonth.of(2026,1));
        List<PayPeriod> empty=payPeriods(blank,YearMonth.of(2026,1));
        eq(empty.size(),1);eq(empty.get(0).closing,null);eq(empty.get(0).income,0L);
        eq(periods.stream().mapToLong(p->p.income).sum(),jan.income);
        eq(periods.stream().mapToLong(p->p.expenses).sum(),jan.expenses);
        List<PayPeriod> anchored=payPeriods(midAnchor,YearMonth.of(2026,1));
        eq(anchored.get(0).closing,-50L);eq(anchored.get(1).opening,-50L);
        eq(anchored.get(1).closing,150L);
        // One-time overrides never multiply or mutate a recurring template.
        Entry utility=e("utility","2026-01-31",10000,Direction.EXPENSE,Repeat.MONTHLY);
        Adjustment moved=new Adjustment("utility",d("2026-01-31"),d("2026-02-02"),13500,false,true);
        Adjustment paycheck=new Adjustment("pay",d("2026-01-01"),d("2026-01-02"),1100,false,true);
        Plan changed=new Plan(d("2026-01-01"),50000L,List.of(utility,weekly),List.of(moved,paycheck));
        Forecast cj=forecast(changed,YearMonth.of(2026,1)),cf=forecast(changed,YearMonth.of(2026,2));
        eq(cj.expenses,0L);eq(cj.income,5100L);eq(cj.closing,55100L);
        eq(cf.opening,55100L);eq(cf.expenses,23500L);eq(cf.closing,35600L);
        eq(cf.lines.stream().filter(x->x.event.entry.id.equals("utility")).map(x->x.event.cents).toList(),List.of(13500L,10000L));
        eq(cf.lines.stream().filter(x->x.event.settled).count(),1L);
        eq(payPeriods(cf,YearMonth.of(2026,2)).stream().mapToLong(x->x.expenses).sum(),23500L);
        eq(forecast(changed,YearMonth.of(2026,3)).expenses,10000L);
        eq(events(changed,d("2026-01-01"),d("2026-01-01")).size(),0);
        eq(events(changed,d("2026-01-02"),d("2026-01-02")).get(0).originalDate,d("2026-01-01"));
        Adjustment collide=new Adjustment("utility",d("2026-01-31"),d("2026-02-28"),13500,false,false);
        Plan sameDay=new Plan(d("2026-01-01"),0L,List.of(utility),List.of(collide));
        List<Event> paired=events(sameDay,d("2026-02-28"),d("2026-02-28"));
        eq(paired.size(),2);eq(paired.get(0).key().equals(paired.get(1).key()),false);
        bad(()->new Plan(d("2026-01-01"),0L,List.of(utility),List.of(moved,moved)));
        bad(()->new Plan(d("2026-01-01"),0L,List.of(),List.of(moved)));
        bad(()->new Plan(d("2026-01-01"),0L,List.of(utility),List.of(new Adjustment("utility",d("2026-01-30"),d("2026-02-02"),100,false,false))));
        bad(()->new Adjustment("utility",d("2026-01-31"),d("2026-02-02"),100,true,true));
        eq(forecast(new Plan(changed.openingDate,changed.openingCents,changed.entries),YearMonth.of(2026,1)).expenses,10000L);
        // Recorded payment history follows actual payment date and never counts estimates.
        List<PaymentMonth> history=paymentHistory(changed,"utility",YearMonth.of(2026,3),3);
        eq(history.size(),3);eq(history.get(0).cents,null);eq(history.get(1).cents,13500L);
        eq(history.get(1).paymentCount,1);eq(history.get(2).cents,null);
        eq(paymentHistory(sameDay,"utility",YearMonth.of(2026,2),2).get(1).cents,null);
        Adjustment paidSecond=new Adjustment("utility",d("2026-02-28"),d("2026-02-28"),10500,false,true);
        Plan twoPaid=new Plan(changed.openingDate,changed.openingCents,changed.entries,List.of(moved,paidSecond));
        PaymentMonth combined=paymentHistory(twoPaid,"utility",YearMonth.of(2026,2),1).get(0);
        eq(combined.cents,24000L);eq(combined.paymentCount,2);
        eq(paymentHistory(changed,"utility",YearMonth.of(2000,1),12).size(),1);
        bad(()->paymentHistory(changed,"pay",YearMonth.of(2026,2),6));
        bad(()->paymentHistory(changed,"unknown",YearMonth.of(2026,2),6));
        bad(()->paymentHistory(changed,"utility",YearMonth.of(2026,2),13));
        Entry splitBill=e("split","2026-02-10",10000,Direction.EXPENSE,Repeat.MONTHLY);
        Payment part1=new Payment("first",d("2026-01-31"),2500);
        Payment part2=new Payment("second",d("2026-02-05"),1500);
        Adjustment partial=new Adjustment("split",d("2026-02-10"),d("2026-02-10"),10000,false,false,List.of(part1,part2));
        Plan split=new Plan(d("2026-01-01"),20000L,List.of(splitBill),List.of(partial));
        eq(partial.paidCents,4000L);eq(partial.remainingCents,6000L);
        eq(forecast(split,YearMonth.of(2026,1)).expenses,2500L);
        eq(forecast(split,YearMonth.of(2026,2)).expenses,7500L);
        eq(forecast(split,YearMonth.of(2026,2)).closing,10000L);
        eq(paymentHistory(split,"split",YearMonth.of(2026,2),2).get(0).cents,2500L);
        eq(paymentHistory(split,"split",YearMonth.of(2026,2),2).get(1).cents,1500L);
        eq(forecast(split,YearMonth.of(2026,3)).expenses,10000L);
        Payment last=new Payment("last",d("2026-03-01"),6000);
        Adjustment completed=new Adjustment("split",d("2026-02-10"),d("2026-02-10"),10000,false,true,List.of(part1,part2,last));
        Plan fully=new Plan(split.openingDate,split.openingCents,split.entries,List.of(completed));
        eq(forecast(fully,YearMonth.of(2026,2)).expenses,1500L);
        eq(forecast(fully,YearMonth.of(2026,3)).expenses,16000L);
        bad(()->new Adjustment("split",d("2026-02-10"),d("2026-02-10"),10000,false,false,List.of(part1,part1)));
        bad(()->new Adjustment("split",d("2026-02-10"),d("2026-02-10"),1000,false,false,List.of(part1)));
        System.out.println("Ledger checks passed");
    }
    public static void main(String[] args){run();}
}
