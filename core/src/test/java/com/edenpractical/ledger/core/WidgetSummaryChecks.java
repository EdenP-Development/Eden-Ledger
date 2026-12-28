package com.edenpractical.ledger.core;
import java.time.*;
import java.util.*;
import static com.edenpractical.ledger.core.Ledger.*;
public final class WidgetSummaryChecks {
    private static void eq(Object expected,Object actual){if(!Objects.equals(expected,actual))throw new AssertionError(expected+" != "+actual);}
    public static void main(String[] args){
        LocalDate today=LocalDate.parse("2027-01-07");
        Entry pay=new Entry("pay","Fictional income",today,80000,Direction.INCOME,Repeat.WEEKLY,true,null,null,1);
        Entry a=new Entry("a","Fictional bill",today,10000,Direction.EXPENSE,Repeat.ONCE,false);
        Entry b=new Entry("b","Fictional bill 2",today.plusDays(1),20000,Direction.EXPENSE,Repeat.ONCE,false);
        Entry c=new Entry("c","Fictional bill 3",today.plusDays(2),30000,Direction.EXPENSE,Repeat.ONCE,false);
        Entry d=new Entry("d","Fictional bill 4",today.plusDays(3),40000,Direction.EXPENSE,Repeat.ONCE,false);
        Plan initial=new Plan(today,15000L,List.of(pay,a,b,c,d));
        WidgetSummary s=WidgetSummary.build(initial,today);
        eq(today,s.nextPayday);eq(1,s.billsThroughPayday);eq(5000L,s.projectedBeforePayday);
        eq(4,s.upcomingCount);eq(3,s.upcoming.size());
        Plan recorded=new Plan(today,15000L,List.of(pay,a,b,c,d),List.of(new Adjustment(pay.id,today,today,80000,false,true),new Adjustment(a.id,today,today,10000,false,true)));
        WidgetSummary settled=WidgetSummary.build(recorded,today);
        eq(today.plusDays(7),settled.nextPayday);eq(3,settled.upcomingCount);eq(3,settled.billsThroughPayday);eq(-5000L,settled.projectedBeforePayday);
        Plan partial=new Plan(today,15000L,List.of(pay,a),List.of(new Adjustment(a.id,today,today,10000,false,false,List.of(new Payment("part",today,4000)))));
        WidgetSummary remainder=WidgetSummary.build(partial,today);
        eq(1,remainder.upcomingCount);eq(6000L,remainder.upcoming.get(0).cents);eq(5000L,remainder.projectedBeforePayday);
        eq(null,WidgetSummary.build(new Plan(today,null,List.of(pay)),today).projectedBeforePayday);
        eq(null,WidgetSummary.build(new Plan(today,15000L,List.of(a)),today).nextPayday);
        eq(0,WidgetSummary.build(new Plan(today,15000L,List.of(a)),today.plusDays(1)).upcomingCount);
        eq(null,WidgetSummary.build(new Plan(today.minusYears(3),15000L,List.of(pay)),today).projectedBeforePayday);
        System.out.println("Widget summary checks passed");
    }
}
