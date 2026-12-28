package com.edenpractical.ledger.core;

import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.*;
import static com.edenpractical.ledger.core.Ledger.*;

/** Bounded read-only summary for home-screen widgets. No new transactions or account balance claims. */
public final class WidgetSummary {
    public final LocalDate today;
    public final List<Event> upcoming;
    public final int upcomingCount;
    public final LocalDate nextPayday;
    public final int billsThroughPayday;
    public final Long projectedBeforePayday;
    private WidgetSummary(LocalDate today,List<Event> upcoming,int upcomingCount,LocalDate nextPayday,int billsThroughPayday,Long projectedBeforePayday){
        this.today=today;this.upcoming=Collections.unmodifiableList(new ArrayList<>(upcoming));this.upcomingCount=upcomingCount;this.nextPayday=nextPayday;this.billsThroughPayday=billsThroughPayday;this.projectedBeforePayday=projectedBeforePayday;
    }
    public static WidgetSummary build(Plan plan,LocalDate today){
        if(plan==null||!validDate(today))throw new IllegalArgumentException("Invalid widget plan or date");
        LocalDate lookahead=today.plusDays(30);
        if(lookahead.isAfter(MAX_DATE))lookahead=MAX_DATE;
        LocalDate billEnd=today.plusDays(13);
        List<Event> events=events(plan,today,lookahead);
        List<Event> upcoming=new ArrayList<>();
        Event next=null;
        for(Event e:events){
            if(e.settled)continue;
            if(e.entry.direction==Direction.EXPENSE&&!e.date.isAfter(billEnd))upcoming.add(e);
            if(e.entry.direction==Direction.INCOME&&next==null)next=e;
        }
        int billCount=0;
        Long projection=null;
        if(next!=null){
            for(Event e:events)if(!e.settled&&e.entry.direction==Direction.EXPENSE&&!e.date.isAfter(next.date))billCount++;
            // Match the same conservative ordering used by the timeline. Limit recurring recomputation in background widgets.
            if(plan.openingCents!=null&&!next.date.isBefore(plan.openingDate)&&ChronoUnit.MONTHS.between(YearMonth.from(plan.openingDate),YearMonth.from(next.date))<=24){
                for(Line line:forecast(plan,YearMonth.from(next.date)).lines)
                    if(line.event.key().equals(next.key())&&line.event.date.equals(next.date)){
                        if(line.balance!=null)projection=Math.subtractExact(line.balance,next.cents);
                        break;
                    }
            }
        }
        return new WidgetSummary(today,upcoming.subList(0,Math.min(3,upcoming.size())),upcoming.size(),next==null?null:next.date,billCount,projection);
    }
}
