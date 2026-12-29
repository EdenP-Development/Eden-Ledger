package com.edenpractical.ledger.core;

import java.time.LocalDate;
import java.net.URI;
import java.time.YearMonth;
import java.time.temporal.ChronoUnit;
import java.util.*;

/** Pure calendar and integer-cents engine. No Android dependencies. */
public final class Ledger {
    private Ledger() {}
    public static final long MAX_CENTS = 1_000_000_000L;
    public static final LocalDate MIN_DATE = LocalDate.of(2000,1,1);
    public static final LocalDate MAX_DATE = LocalDate.of(2100,12,31);
    public enum Direction { INCOME, EXPENSE }
    public enum Repeat { ONCE, WEEKLY, BIWEEKLY, MONTHLY, ANNUAL }
    /** Public sign-in page only, no URL credentials, fragments or query/session tokens. */
    public static String paymentLink(String input){
        if(input==null||input.trim().isEmpty())return null;
        String value=input.trim();
        if(value.length()>512)throw new IllegalArgumentException("Payment link too long");
        URI uri=URI.create(value);
        String host=uri.getHost();
        if(!"https".equalsIgnoreCase(uri.getScheme())||host==null||host.indexOf('.')<=0||
           !host.matches("[A-Za-z0-9.-]+")||host.matches("[0-9.]+")||uri.getUserInfo()!=null||
           uri.getRawQuery()!=null||uri.getRawFragment()!=null||(uri.getPort()!=-1&&uri.getPort()!=443))
            throw new IllegalArgumentException("Use a clean HTTPS payment website without login/session tokens");
        return "https://"+host.toLowerCase(Locale.ROOT)+(uri.getRawPath()==null?"":uri.getRawPath());
    }
    /** Android launcher package, never an arbitrary intent or component name. */
    public static String paymentApp(String input){
        if(input==null||input.trim().isEmpty())return null;
        String value=input.trim();
        if(value.length()>200||!value.matches("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+"))
            throw new IllegalArgumentException("Invalid payment app package");
        return value;
    }
    public static final class Entry {
        public final String id, name;
        public final LocalDate date;
        public final long cents;
        public final Direction direction;
        public final Repeat repeat;
        public final boolean estimated;
        public final String paymentUrl, paymentAppPackage;
        public final int officialPaydayOffset; // days after expected deposit; weekly/biweekly only
        public final Integer occurrenceLimit; // null = repeat indefinitely; otherwise count from first scheduled date
        public Entry(String id,String name,LocalDate date,long cents,Direction direction,Repeat repeat,boolean estimated) {
            this(id,name,date,cents,direction,repeat,estimated,null);
        }
        public Entry(String id,String name,LocalDate date,long cents,Direction direction,Repeat repeat,boolean estimated,String paymentUrl) {
            this(id,name,date,cents,direction,repeat,estimated,paymentUrl,null);
        }
        public Entry(String id,String name,LocalDate date,long cents,Direction direction,Repeat repeat,boolean estimated,String paymentUrl,String paymentAppPackage) {
            this(id,name,date,cents,direction,repeat,estimated,paymentUrl,paymentAppPackage,0);
        }
        public Entry(String id,String name,LocalDate date,long cents,Direction direction,Repeat repeat,boolean estimated,String paymentUrl,String paymentAppPackage,int officialPaydayOffset) {
            this(id,name,date,cents,direction,repeat,estimated,paymentUrl,paymentAppPackage,officialPaydayOffset,null);
        }
        public Entry(String id,String name,LocalDate date,long cents,Direction direction,Repeat repeat,boolean estimated,String paymentUrl,String paymentAppPackage,int officialPaydayOffset,Integer occurrenceLimit) {
            if(officialPaydayOffset<0||officialPaydayOffset>3||(officialPaydayOffset>0&&(direction!=Direction.INCOME||(repeat!=Repeat.WEEKLY&&repeat!=Repeat.BIWEEKLY)||!validDate(date)||!validDate(date.plusDays(officialPaydayOffset)))))
                throw new IllegalArgumentException("Invalid early deposit offset");
            this.officialPaydayOffset=officialPaydayOffset;
            if(id==null||id.trim().isEmpty()||id.length()>80||name==null||name.trim().isEmpty()||name.length()>100||
               !validDate(date)||cents<=0||cents>MAX_CENTS||direction==null||repeat==null)
                throw new IllegalArgumentException("Invalid entry");
            this.paymentUrl=paymentLink(paymentUrl);
            this.paymentAppPackage=paymentApp(paymentAppPackage);
            if((this.paymentUrl!=null||this.paymentAppPackage!=null)&&direction!=Direction.EXPENSE)throw new IllegalArgumentException("Payment link belongs to a bill");
            if(occurrenceLimit!=null&&(direction!=Direction.EXPENSE||repeat==Repeat.ONCE||occurrenceLimit<1||occurrenceLimit>600||
                !validDate(scheduledDate(date,repeat,occurrenceLimit-1L))))throw new IllegalArgumentException("Invalid installment count");
            this.occurrenceLimit=occurrenceLimit;
            this.id=id;this.name=name.trim();this.date=date;this.cents=cents;this.direction=direction;this.repeat=repeat;this.estimated=estimated;
        }
        public LocalDate finalScheduledDate(){return occurrenceLimit==null?null:scheduledDate(date,repeat,occurrenceLimit-1L);}
    }
    private static LocalDate scheduledDate(LocalDate first,Repeat repeat,long index){
        switch(repeat){
            case WEEKLY:return first.plusWeeks(index);
            case BIWEEKLY:return first.plusWeeks(index*2);
            case MONTHLY:return first.plusMonths(index);
            case ANNUAL:return first.plusYears(index);
            default:return first;
        }
    }
    public static final class Payment {
        public final String id;
        public final LocalDate date;
        public final long cents;
        public Payment(String id,LocalDate date,long cents){
            if(id==null||id.trim().isEmpty()||id.length()>80||!validDate(date)||cents<=0||cents>MAX_CENTS)
                throw new IllegalArgumentException("Invalid payment");
            this.id=id;this.date=date;this.cents=cents;
        }
    }
    /** A single occurrence identified by its original recurrence date, even when rescheduled. */
    public static final class Adjustment {
        public final String entryId;
        public final LocalDate originalDate,date;
        public final long cents;
        public final boolean estimated,settled;
        public final List<Payment> payments;
        public final long paidCents,remainingCents;
        public Adjustment(String entryId,LocalDate originalDate,LocalDate date,long cents,boolean estimated,boolean settled){
            this(entryId,originalDate,date,cents,estimated,settled,Collections.emptyList());
        }
        public Adjustment(String entryId,LocalDate originalDate,LocalDate date,long cents,boolean estimated,boolean settled,List<Payment> payments){
            if(entryId==null||!validDate(originalDate)||!validDate(date)||cents<=0||cents>MAX_CENTS||settled&&estimated)
                throw new IllegalArgumentException("Invalid adjustment");
            if(payments==null||payments.size()>50)throw new IllegalArgumentException("Invalid payment list");
            long sum=0;
            Set<String> ids=new HashSet<>();
            for(Payment payment:payments){
                if(payment==null||!ids.add(payment.id))throw new IllegalArgumentException("Duplicate payment");
                sum=Math.addExact(sum,payment.cents);
            }
            if(sum>cents||(!payments.isEmpty()&&(estimated||settled!=(sum==cents))))
                throw new IllegalArgumentException("Invalid payment total or status");
            this.payments=Collections.unmodifiableList(new ArrayList<>(payments));
            this.paidCents=payments.isEmpty()&&settled?cents:sum;
            this.remainingCents=cents-paidCents;
            this.entryId=entryId;this.originalDate=originalDate;this.date=date;
            this.cents=cents;this.estimated=estimated;this.settled=settled;
        }
        public String key(){return entryId+":"+originalDate;}
    }
    /** Imported actual cash movement before the active schedule AND opening-balance anchor.
     * Never included in forecast cash movement. */
    public static final class HistoricalPayment {
        public final String id,entryId;
        public final LocalDate date;
        public final long cents;
        public HistoricalPayment(String id,String entryId,LocalDate date,long cents){
            if(id==null||id.trim().isEmpty()||id.length()>80||entryId==null||entryId.trim().isEmpty()||entryId.length()>80||
               !validDate(date)||cents<=0||cents>MAX_CENTS)throw new IllegalArgumentException("Invalid historical payment");
            this.id=id;this.entryId=entryId;this.date=date;this.cents=cents;
        }
    }
    private static List<Object> paymentFingerprint(String entryId,LocalDate date,long cents){
        return Arrays.asList(entryId,date,cents);
    }
    public enum DebtType { CREDIT_CARD, VEHICLE, BNPL, PERSONAL, MORTGAGE, STUDENT, MEDICAL, OTHER }
    /** User-entered debt snapshot, not a scheduled transaction or inferred payoff. */
    public static final class Debt {
        public final String id,name,group,linkedEntryId;
        public final DebtType type;
        public final long balanceCents;
        public final Long minimumCents;
        public final Integer aprBps,remainingInstallments;
        public final LocalDate balanceDate,nextDue;
        public Debt(String id,String name,DebtType type,String group,long balanceCents,LocalDate balanceDate,Long minimumCents,Integer aprBps,Integer remainingInstallments,LocalDate nextDue,String linkedEntryId){
            if(id==null||id.trim().isEmpty()||id.length()>80||name==null||name.trim().isEmpty()||name.length()>100||
                type==null||group==null||group.trim().isEmpty()||group.length()>80||balanceCents<0||balanceCents>MAX_CENTS||!validDate(balanceDate)||
                (minimumCents!=null&&(minimumCents<0||minimumCents>MAX_CENTS))||(aprBps!=null&&(aprBps<0||aprBps>100000))||
                (remainingInstallments!=null&&(remainingInstallments<0||remainingInstallments>600))||(nextDue!=null&&!validDate(nextDue))||
                (linkedEntryId!=null&&(linkedEntryId.trim().isEmpty()||linkedEntryId.length()>80)))
                throw new IllegalArgumentException("Invalid debt account");
            this.id=id;this.name=name.trim();this.type=type;this.group=group.trim();this.balanceCents=balanceCents;this.balanceDate=balanceDate;
            this.minimumCents=minimumCents;this.aprBps=aprBps;this.remainingInstallments=remainingInstallments;this.nextDue=nextDue;this.linkedEntryId=linkedEntryId;
        }
        public Debt withoutLink(){return new Debt(id,name,type,group,balanceCents,balanceDate,minimumCents,aprBps,remainingInstallments,nextDue,null);}
    }
    /** Group totals keep unknown minimum counts explicit; paid accounts do not contribute an obligation. */
    public static final class DebtTotals {
        public final long balanceCents,knownMinimumCents;
        public final int activeCount,unknownMinimumCount;
        private DebtTotals(long balanceCents,long knownMinimumCents,int activeCount,int unknownMinimumCount){
            this.balanceCents=balanceCents;this.knownMinimumCents=knownMinimumCents;this.activeCount=activeCount;this.unknownMinimumCount=unknownMinimumCount;
        }
    }
    public static DebtTotals debtTotals(List<Debt> debts){
        long balance=0,minimum=0;int active=0,unknown=0;
        for(Debt debt:debts){
            balance=Math.addExact(balance,debt.balanceCents);
            if(debt.balanceCents==0)continue;
            active++;
            if(debt.minimumCents==null)unknown++;else minimum=Math.addExact(minimum,debt.minimumCents);
        }
        return new DebtTotals(balance,minimum,active,unknown);
    }
    public static final class Plan {
        public final LocalDate openingDate;
        public final Long openingCents; // null: not yet specified
        public final List<Entry> entries;
        public final List<Adjustment> adjustments;
        public final List<HistoricalPayment> history;
        public final List<Debt> debts;
        public Plan(LocalDate openingDate,Long openingCents,List<Entry> entries) {
            this(openingDate,openingCents,entries,Collections.emptyList());
        }
        public Plan(LocalDate openingDate,Long openingCents,List<Entry> entries,List<Adjustment> adjustments) {
            this(openingDate,openingCents,entries,adjustments,Collections.emptyList());
        }
        public Plan(LocalDate openingDate,Long openingCents,List<Entry> entries,List<Adjustment> adjustments,List<HistoricalPayment> history) {
            this(openingDate,openingCents,entries,adjustments,history,Collections.emptyList());
        }
        public Plan(LocalDate openingDate,Long openingCents,List<Entry> entries,List<Adjustment> adjustments,List<HistoricalPayment> history,List<Debt> debts) {
            if(!validDate(openingDate)||openingCents!=null&&(openingCents < -MAX_CENTS||openingCents > MAX_CENTS)||
               entries==null||entries.size()>500) throw new IllegalArgumentException("Invalid plan");
            Set<String> ids=new HashSet<>();
            for(Entry e: entries) if(e==null||!ids.add(e.id)) throw new IllegalArgumentException("Duplicate entry");
            if(adjustments==null||adjustments.size()>2000)throw new IllegalArgumentException("Too many adjustments");
            Map<String,Entry> byId=new HashMap<>();
            for(Entry e:entries)byId.put(e.id,e);
            Set<String> keys=new HashSet<>();
            for(Adjustment a:adjustments){
                if(a==null||!keys.add(a.key())||!byId.containsKey(a.entryId)||
                   (!a.payments.isEmpty()&&byId.get(a.entryId).direction!=Direction.EXPENSE)||
                   events(Collections.singletonList(byId.get(a.entryId)),a.originalDate,a.originalDate).isEmpty())
                    throw new IllegalArgumentException("Invalid or duplicate occurrence");
            }
            if(history==null||history.size()>2000)throw new IllegalArgumentException("Too many historical payments");
            Set<String> historyIds=new HashSet<>();
            Set<List<Object>> fingerprints=new HashSet<>();
            for(Adjustment a:adjustments){
                if(a.payments.isEmpty()&&a.settled)fingerprints.add(paymentFingerprint(a.entryId,a.date,a.cents));
                else for(Payment p:a.payments)fingerprints.add(paymentFingerprint(a.entryId,p.date,p.cents));
            }
            for(HistoricalPayment payment:history){
                Entry entry=payment==null?null:byId.get(payment.entryId);
                if(entry==null||entry.direction!=Direction.EXPENSE||
                   !payment.date.isBefore(openingDate)||!payment.date.isBefore(entry.date)||
                   !historyIds.add(payment.id)||!fingerprints.add(paymentFingerprint(payment.entryId,payment.date,payment.cents)))
                    throw new IllegalArgumentException("Historical payment must be unique and before the opening balance and bill schedule");
            }
            if(debts==null||debts.size()>200)throw new IllegalArgumentException("Too many debt accounts");
            Set<String> debtIds=new HashSet<>(),linkedBills=new HashSet<>();
            for(Debt debt:debts){
                if(debt==null||!debtIds.add(debt.id))throw new IllegalArgumentException("Duplicate debt account");
                if(debt.linkedEntryId!=null){
                    Entry bill=byId.get(debt.linkedEntryId);
                    if(bill==null||bill.direction!=Direction.EXPENSE||!linkedBills.add(debt.linkedEntryId))
                        throw new IllegalArgumentException("Debt link must match a unique existing bill");
                }
            }
            this.debts=Collections.unmodifiableList(new ArrayList<>(debts));
            this.history=Collections.unmodifiableList(new ArrayList<>(history));
            this.adjustments=Collections.unmodifiableList(new ArrayList<>(adjustments));
            this.openingDate=openingDate;this.openingCents=openingCents;
            this.entries=Collections.unmodifiableList(new ArrayList<>(entries));
        }
    }
    public static final class Event {
        public final Entry entry;
        public final LocalDate date;
        public final LocalDate originalDate;
        public final long cents;
        public final boolean estimated,settled;
        public Event(Entry entry,LocalDate date){this(entry,date,date,entry.cents,entry.estimated,false);}
        public final String paymentId;
        public final boolean splitRemainder;
        private Event(Entry entry,LocalDate originalDate,LocalDate date,long cents,boolean estimated,boolean settled){
            this(entry,originalDate,date,cents,estimated,settled,null,false);
        }
        private Event(Entry entry,LocalDate originalDate,LocalDate date,long cents,boolean estimated,boolean settled,String paymentId,boolean splitRemainder){
            this.entry=entry;this.originalDate=originalDate;this.date=date;this.cents=cents;this.estimated=estimated;this.settled=settled;this.paymentId=paymentId;this.splitRemainder=splitRemainder;
        }
        public String occurrenceKey(){return entry.id+":"+originalDate;}
        public String key(){return paymentId==null?"occ:"+occurrenceKey():"pay:"+entry.id.length()+":"+occurrenceKey()+":"+paymentId;}
        public long delta(){return entry.direction==Direction.INCOME?cents:-cents;}
    }
    public static final class Line {
        public final Event event; public final Long balance;
        Line(Event event,Long balance){this.event=event;this.balance=balance;}
    }
    public static final class Forecast {
        public final long income,expenses;
        public final Long opening,closing,lowest;
        public final LocalDate firstShortfall;
        public final List<Line> lines;
        Forecast(long income,long expenses,Long opening,Long closing,Long lowest,LocalDate firstShortfall,List<Line> lines){
           this.income=income;this.expenses=expenses;this.opening=opening;this.closing=closing;this.lowest=lowest;this.firstShortfall=firstShortfall;
           this.lines=Collections.unmodifiableList(lines);
        }
    }
    public static boolean validDate(LocalDate date){return date!=null&&!date.isBefore(MIN_DATE)&&!date.isAfter(MAX_DATE);}
    public static List<Event> events(List<Entry> entries,LocalDate from,LocalDate through){
        if(!validDate(from)||!validDate(through)||through.isBefore(from))throw new IllegalArgumentException("Invalid range");
        List<Event> result=new ArrayList<>();
        for(Entry e:entries){
            if(e.date.isAfter(through))continue;
            LocalDate start=from.isAfter(e.date)?from:e.date;
            if(e.repeat==Repeat.ONCE){if(!e.date.isBefore(from))result.add(new Event(e,e.date));continue;}
            if(e.repeat==Repeat.WEEKLY||e.repeat==Repeat.BIWEEKLY){
                long interval=e.repeat==Repeat.WEEKLY?7:14;
                long days=ChronoUnit.DAYS.between(e.date,start);
                long step=(days+interval-1)/interval;
                LocalDate d=e.date.plusDays(step*interval);
                while(!d.isAfter(through)&&(e.occurrenceLimit==null||step<e.occurrenceLimit)){result.add(new Event(e,d));d=d.plusDays(interval);step++;}
            }else{
                long interval=e.repeat==Repeat.MONTHLY?1:12;
                long offset=ChronoUnit.MONTHS.between(YearMonth.from(e.date),YearMonth.from(start));
                long step=Math.max(0,offset/interval);
                while(e.occurrenceLimit==null||step<e.occurrenceLimit){
                    YearMonth month=YearMonth.from(e.date).plusMonths(step*interval);
                    LocalDate d=month.atDay(Math.min(e.date.getDayOfMonth(),month.lengthOfMonth()));
                    if(d.isAfter(through))break;
                    if(!d.isBefore(start))result.add(new Event(e,d));
                    step++;
                }
            }
        }
        // Conservative: expenses before deposits on the same date. Deterministic tie break.
        result.sort(Comparator.comparing((Event e)->e.date)
          .thenComparingInt(e->e.entry.direction==Direction.EXPENSE?0:1)
          .thenComparing(e->e.entry.id));
        return result;
    }
    /** Record a standalone actual expense, preserving existing schedules and history.
     * This is not a payment against an existing bill; that uses its occurrence adjustment. */
    public static Plan recordExpense(Plan plan,String id,String name,LocalDate date,long cents,LocalDate today){
        if(plan==null||!validDate(today)||!validDate(date)||date.isAfter(today))throw new IllegalArgumentException("Enter an actual expense date no later than today");
        if(plan.entries.stream().anyMatch(e->e.id.equals(id)))throw new IllegalArgumentException("Expense already exists");
        Entry expense=new Entry(id,name,date,cents,Direction.EXPENSE,Repeat.ONCE,false);
        List<Entry> entries=new ArrayList<>(plan.entries);
        entries.add(expense);
        List<Adjustment> adjustments=new ArrayList<>(plan.adjustments);
        adjustments.add(new Adjustment(expense.id,date,date,cents,false,true));
        return new Plan(plan.openingDate,plan.openingCents,entries,adjustments,plan.history,plan.debts);
    }
    /** Original official payday markers, not extra transactions. Actual deposit edits do not move them. */
    public static Map<LocalDate,Integer> officialPaydays(Plan plan,YearMonth month){
        LocalDate first=month.atDay(1),last=month.atEndOfMonth();
        if(!validDate(first)||!validDate(last))throw new IllegalArgumentException("Invalid month");
        LocalDate before=first.minusDays(3);
        if(before.isBefore(MIN_DATE))before=MIN_DATE;
        Map<LocalDate,Integer> result=new HashMap<>();
        List<Entry> early=new ArrayList<>();
        for(Entry e:plan.entries)if(e.officialPaydayOffset>0)early.add(e);
        for(Event e:events(early,before,last)){
            LocalDate official=e.originalDate.plusDays(e.entry.officialPaydayOffset);
            if(!official.isBefore(first)&&!official.isAfter(last))result.merge(official,1,Integer::sum);
        }
        return Collections.unmodifiableMap(result);
    }
    /** Recorded settled amounts by actual payment date. A missing month is not a zero-dollar bill. */
    public static final class PaymentMonth {
        public final YearMonth month;
        public final Long cents;
        public final int paymentCount;
        PaymentMonth(YearMonth month,Long cents,int paymentCount){
            this.month=month;this.cents=cents;this.paymentCount=paymentCount;
        }
    }
    public static List<PaymentMonth> paymentHistory(Plan plan,String entryId,YearMonth end,int months){
        if(plan==null||entryId==null||end==null||months<1||months>12||!validDate(end.atEndOfMonth())||
           plan.entries.stream().noneMatch(e->e.id.equals(entryId)&&e.direction==Direction.EXPENSE))
            throw new IllegalArgumentException("Invalid payment history range or bill");
        YearMonth first=end.minusMonths(months-1);
        if(first.isBefore(YearMonth.from(MIN_DATE)))first=YearMonth.from(MIN_DATE);
        Map<YearMonth,Long> totals=new HashMap<>();
        Map<YearMonth,Integer> counts=new HashMap<>();
        for(Adjustment a:plan.adjustments){
            if(!a.entryId.equals(entryId))continue;
            List<Payment> paid=a.payments.isEmpty()&&a.settled?
                Collections.singletonList(new Payment("legacy",a.date,a.cents)):a.payments;
            for(Payment payment:paid){
                YearMonth m=YearMonth.from(payment.date);
                if(m.isBefore(first)||m.isAfter(end))continue;
                totals.merge(m,payment.cents,Math::addExact);
                counts.merge(m,1,Integer::sum);
            }
        }
        for(HistoricalPayment payment:plan.history){
            if(!payment.entryId.equals(entryId))continue;
            YearMonth m=YearMonth.from(payment.date);
            if(m.isBefore(first)||m.isAfter(end))continue;
            totals.merge(m,payment.cents,Math::addExact);
            counts.merge(m,1,Integer::sum);
        }
        List<PaymentMonth> result=new ArrayList<>();
        for(YearMonth m=first;!m.isAfter(end);m=m.plusMonths(1))
            result.add(new PaymentMonth(m,totals.get(m),counts.getOrDefault(m,0)));
        return Collections.unmodifiableList(result);
    }
    /** Resolve every override exactly once, including moves into or out of the requested range. */
    public static List<Event> events(Plan plan,LocalDate from,LocalDate through){
        List<Event> result=events(plan.entries,from,through);
        Map<String,Adjustment> overrides=new HashMap<>();
        for(Adjustment a:plan.adjustments)overrides.put(a.key(),a);
        result.removeIf(e->overrides.containsKey(e.occurrenceKey()));
        Map<String,Entry> entries=new HashMap<>();
        for(Entry e:plan.entries)entries.put(e.id,e);
        for(Adjustment a:plan.adjustments){
            if(a.payments.isEmpty()){
                if(!a.date.isBefore(from)&&!a.date.isAfter(through))
                    result.add(new Event(entries.get(a.entryId),a.originalDate,a.date,a.cents,a.estimated,a.settled));
            }else{
                for(Payment payment:a.payments)
                    if(!payment.date.isBefore(from)&&!payment.date.isAfter(through))
                        result.add(new Event(entries.get(a.entryId),a.originalDate,payment.date,payment.cents,false,true,payment.id,false));
                if(a.remainingCents>0&&!a.date.isBefore(from)&&!a.date.isAfter(through))
                    result.add(new Event(entries.get(a.entryId),a.originalDate,a.date,a.remainingCents,false,false,null,true));
            }
        }
        result.sort(Comparator.comparing((Event e)->e.date)
            .thenComparingInt(e->e.entry.direction==Direction.EXPENSE?0:1)
            .thenComparing(e->e.entry.id).thenComparing(e->e.originalDate).thenComparing(Event::key));
        return result;
    }
    /** Month-clipped funding windows; a new income date starts the next window.
     * Same-day expenses belong to the preceding window, consistent with forecast ordering.
     * These are planned funding windows, not actual employer payroll periods. */
    public static final class PayPeriod {
        public final LocalDate start, end, nextPayday;
        public final boolean startsWithPayday;
        public final long income, expenses;
        public final Long opening, closing;
        PayPeriod(LocalDate start,LocalDate end,LocalDate nextPayday,boolean startsWithPayday,
                  long income,long expenses,Long opening,Long closing) {
            this.start=start;this.end=end;this.nextPayday=nextPayday;this.startsWithPayday=startsWithPayday;
            this.income=income;this.expenses=expenses;this.opening=opening;this.closing=closing;
        }
    }

    public static List<PayPeriod> payPeriods(Forecast forecast,YearMonth month) {
        LocalDate first=month.atDay(1),last=month.atEndOfMonth();
        if(!validDate(first)||!validDate(last))throw new IllegalArgumentException("Invalid month");
        List<PayPeriod> periods=new ArrayList<>();
        LocalDate start=first;
        boolean hasPayday=false,hasLines=false;
        long income=0,expenses=0;
        Long opening=forecast.opening,closing=opening;
        for(Line line:forecast.lines) {
            Event event=line.event;
            if(event.date.isBefore(first)||event.date.isAfter(last))throw new IllegalArgumentException("Forecast month mismatch");
            boolean deposit=event.entry.direction==Direction.INCOME;
            if(deposit&&(!hasPayday||!event.date.equals(start))) {
                // The forecast may establish an opening anchor since the last line.
                if(line.balance!=null)closing=Math.subtractExact(line.balance,event.delta());
                // Suppress an empty leading segment if the first event is income on the first day.
                if(hasLines||start.isBefore(event.date)) {
                    periods.add(new PayPeriod(start,event.date,event.date,hasPayday,income,expenses,opening,closing));
                }
                start=event.date;
                opening=closing;
                income=0;expenses=0;
                hasPayday=true;
            }
            if(deposit)income=Math.addExact(income,event.cents);
            else expenses=Math.addExact(expenses,event.cents);
            hasLines=true;
            closing=line.balance;
        }
        periods.add(new PayPeriod(start,last,null,hasPayday,income,expenses,opening,forecast.closing));
        return Collections.unmodifiableList(periods);
    }

    public static Forecast forecast(Plan plan,YearMonth month){
        LocalDate first=month.atDay(1), last=month.atEndOfMonth();
        if(!validDate(first)||!validDate(last))throw new IllegalArgumentException("Invalid month");
        Long opening=plan.openingCents;
        if(first.isBefore(plan.openingDate))opening=null;
        else if(opening!=null&&first.isAfter(plan.openingDate)){
            // Prior months summed in month-sized chunks to bound memory.
            LocalDate cursor=plan.openingDate;
            while(cursor.isBefore(first)){
                LocalDate end=YearMonth.from(cursor).atEndOfMonth();
                if(!end.isBefore(first))end=first.minusDays(1);
                for(Event e:events(plan,cursor,end))opening=Math.addExact(opening,e.delta());
                cursor=end.plusDays(1);
            }
        }
        Long balance=opening,lowest=opening;
        LocalDate shortfall=opening!=null&&opening<0?first:null;
        long income=0,expenses=0;
        List<Line> lines=new ArrayList<>();
        boolean started=!first.isBefore(plan.openingDate);
        if(!started&&!last.isBefore(plan.openingDate)&&plan.openingCents!=null){
            lowest=plan.openingCents;
            if(lowest<0)shortfall=plan.openingDate;
        }
        for(Event event:events(plan,first,last)){
            if(event.entry.direction==Direction.INCOME)income=Math.addExact(income,event.cents);
            else expenses=Math.addExact(expenses,event.cents);
            // Opening balance is valid immediately before openingDate events, not earlier.
            if(!started&&!event.date.isBefore(plan.openingDate)){balance=plan.openingCents;started=true;}
            if(balance!=null){
                balance=Math.addExact(balance,event.delta());
                if(lowest==null||balance<lowest)lowest=balance;
                if(balance<0&&shortfall==null)shortfall=event.date;
            }
            lines.add(new Line(event,balance));
        }
        if(!started&&!last.isBefore(plan.openingDate))balance=plan.openingCents;
        return new Forecast(income,expenses,opening,balance,lowest,shortfall,lines);
    }
}
