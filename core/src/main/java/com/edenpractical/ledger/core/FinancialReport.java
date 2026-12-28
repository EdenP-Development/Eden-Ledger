package com.edenpractical.ledger.core;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.*;
import static com.edenpractical.ledger.core.Ledger.*;

/** A report is a projection of a local plan, not a backup or verified bank statement. */
public final class FinancialReport {
    private FinancialReport(){}
    public static final class Month {
        public final YearMonth month;
        public final long recordedIncome,recordedExpenses,plannedIncome,plannedExpenses,estimatedIncome,estimatedExpenses;
        public final int recordedIncomeCount,recordedExpenseCount,plannedIncomeCount,plannedExpenseCount;
        public final Long projectedOpening,projectedClosing,projectedLowest;
        public final LocalDate projectedShortfall;
        Month(YearMonth month,Forecast forecast,List<HistoricalPayment> history){
            this.month=month;
            long ri=0,re=0,pi=0,pe=0,ei=0,ee=0;
            int ric=0,rec=0,pic=0,pec=0;
            for(Line line:forecast.lines){
                Event event=line.event;
                boolean income=event.entry.direction==Direction.INCOME;
                if(event.settled){
                    if(income){ri=Math.addExact(ri,event.cents);ric++;}
                    else{re=Math.addExact(re,event.cents);rec++;}
                }else if(income){
                    pi=Math.addExact(pi,event.cents);pic++;
                    if(event.estimated)ei=Math.addExact(ei,event.cents);
                }else{
                    pe=Math.addExact(pe,event.cents);pec++;
                    if(event.estimated)ee=Math.addExact(ee,event.cents);
                }
            }
            for(HistoricalPayment p:history){re=Math.addExact(re,p.cents);rec++;}
            recordedIncome=ri;recordedExpenses=re;plannedIncome=pi;plannedExpenses=pe;estimatedIncome=ei;estimatedExpenses=ee;
            recordedIncomeCount=ric;recordedExpenseCount=rec;plannedIncomeCount=pic;plannedExpenseCount=pec;
            projectedOpening=forecast.opening;projectedClosing=forecast.closing;projectedLowest=forecast.lowest;projectedShortfall=forecast.firstShortfall;
        }
    }
    /** Deliberately no account ID, schedule ID, link, application package, balance from bank, or note field. */
    public static final class Detail {
        public final String name;
        public final LocalDate date;
        public final Direction direction;
        public final long cents;
        public final boolean recorded,estimated;
        public final String kind;
        Detail(HistoricalPayment p,Entry e){name=e.name;date=p.date;direction=Direction.EXPENSE;cents=p.cents;recorded=true;estimated=false;kind="historical-payment";}
        Detail(Event e){
            name=e.entry.name;date=e.date;direction=e.entry.direction;cents=e.cents;recorded=e.settled;estimated=e.estimated;
            kind=e.paymentId!=null?"partial-payment":e.splitRemainder?"remaining":"occurrence";
        }
    }
    public static final class Snapshot {
        public final YearMonth first,last;
        public final LocalDate generated;
        public final boolean includeDetails;
        public final List<Month> months;
        public final List<Detail> details;
        Snapshot(YearMonth first,YearMonth last,LocalDate generated,boolean includeDetails,List<Month> months,List<Detail> details){
            this.first=first;this.last=last;this.generated=generated;this.includeDetails=includeDetails;
            this.months=Collections.unmodifiableList(months);this.details=Collections.unmodifiableList(details);
        }
    }
    /** Inclusive month range; max 12. Recorded and remaining planned rows never overlap. */
    public static Snapshot build(Plan plan,YearMonth first,YearMonth last,LocalDate generated,boolean includeDetails){
        if(plan==null||first==null||last==null||generated==null||!validDate(first.atDay(1))||
           !validDate(last.atEndOfMonth())||last.isBefore(first)||last.isAfter(first.plusMonths(11)))
            throw new IllegalArgumentException("Choose 1 to 12 calendar months");
        List<Month> months=new ArrayList<>();
        List<Detail> details=new ArrayList<>();
        for(YearMonth month=first;!month.isAfter(last);month=month.plusMonths(1)){
            Forecast f=forecast(plan,month);
            List<HistoricalPayment> past=new ArrayList<>();
            for(HistoricalPayment p:plan.history)if(YearMonth.from(p.date).equals(month))past.add(p);
            months.add(new Month(month,f,past));
            if(includeDetails){
                for(Line line:f.lines)details.add(new Detail(line.event));
                for(HistoricalPayment p:past)for(Entry e:plan.entries)if(e.id.equals(p.entryId)){details.add(new Detail(p,e));break;}
            }
        }
        details.sort(Comparator.comparing((Detail d)->d.date).thenComparing(d->d.direction).thenComparing(d->d.name));
        return new Snapshot(first,last,generated,includeDetails,months,details);
    }
}
