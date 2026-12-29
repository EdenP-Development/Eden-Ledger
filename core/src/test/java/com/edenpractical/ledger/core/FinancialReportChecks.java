package com.edenpractical.ledger.core;

import java.time.*;
import java.util.*;
import static com.edenpractical.ledger.core.Ledger.*;

public class FinancialReportChecks {
    static void eq(Object actual,Object expected){if(!Objects.equals(actual,expected))throw new AssertionError(actual+" != "+expected);}
    static void bad(Runnable action){try{action.run();}catch(IllegalArgumentException expected){return;}throw new AssertionError("Expected rejection");}
    static LocalDate d(String text){return LocalDate.parse(text);}
    public static void main(String[] args){
        Entry bill=new Entry("private-id","Synthetic bill",d("2027-01-05"),10000,Direction.EXPENSE,Repeat.MONTHLY,false,"https://example.com/pay","com.example.billing");
        Entry income=new Entry("pay","Synthetic payday",d("2027-01-07"),50000,Direction.INCOME,Repeat.WEEKLY,true);
        Adjustment split=new Adjustment(bill.id,d("2027-01-05"),d("2027-01-05"),10000,false,false,List.of(new Payment("first",d("2026-12-30"),2500)));
        Adjustment paid=new Adjustment(income.id,d("2027-01-07"),d("2027-01-07"),51000,false,true);
        Plan plan=new Plan(d("2026-12-01"),20000L,List.of(bill,income),List.of(split,paid));
        FinancialReport.Snapshot summary=FinancialReport.build(plan,YearMonth.of(2026,12),YearMonth.of(2027,1),d("2027-01-08"),false);
        eq(summary.details.size(),0);eq(summary.months.size(),2);
        FinancialReport.Month dec=summary.months.get(0),jan=summary.months.get(1);
        eq(dec.recordedExpenses,2500L);eq(dec.recordedExpenseCount,1);eq(dec.plannedExpenses,0L);
        eq(jan.recordedExpenses,0L);eq(jan.recordedExpenseCount,0);eq(jan.plannedExpenses,7500L);
        eq(jan.recordedIncome,51000L);eq(jan.recordedIncomeCount,1);
        eq(jan.plannedIncome,150000L);eq(jan.estimatedIncome,150000L);
        FinancialReport.Snapshot detail=FinancialReport.build(plan,YearMonth.of(2026,12),YearMonth.of(2027,1),d("2027-01-08"),true);
        eq(detail.details.stream().filter(x->x.kind.equals("partial-payment")).count(),1L);
        eq(detail.details.stream().filter(x->x.kind.equals("remaining")).count(),1L);
        eq(detail.details.stream().filter(x->x.direction==Direction.EXPENSE).mapToLong(x->x.cents).sum(),10000L);
        FinancialReport.Month empty=FinancialReport.build(new Plan(d("2027-01-01"),null,List.of()),YearMonth.of(2027,1),YearMonth.of(2027,1),d("2027-01-08"),false).months.get(0);
        eq(empty.recordedExpenseCount,0);eq(empty.projectedClosing,null);
        bad(()->FinancialReport.build(plan,YearMonth.of(2026,1),YearMonth.of(2027,1),d("2027-01-08"),false));
        bad(()->FinancialReport.build(plan,YearMonth.of(2027,2),YearMonth.of(2027,1),d("2027-01-08"),false));
        Debt card=new Debt("private-debt","Fictional card",DebtType.CREDIT_CARD,"Private group",100000,d("2027-01-08"),2500L,2499,null,null,bill.id);
        Debt installment=new Debt("private-installment","Fictional installment",DebtType.BNPL,"Other group",30000,d("2027-01-06"),null,0,3,d("2027-01-20"),null);
        Plan debts=new Plan(plan.openingDate,plan.openingCents,plan.entries,plan.adjustments,plan.history,List.of(card,installment));
        eq(FinancialReport.build(debts,YearMonth.of(2027,1),YearMonth.of(2027,1),d("2027-01-08"),false).debt,null);
        FinancialReport.Snapshot debtSummary=FinancialReport.build(debts,YearMonth.of(2027,1),YearMonth.of(2027,1),d("2027-01-08"),false,true,false);
        eq(debtSummary.debt.totals.balanceCents,130000L);eq(debtSummary.debt.totals.knownMinimumCents,2500L);eq(debtSummary.debt.totals.unknownMinimumCount,1);
        eq(debtSummary.debt.details.size(),0);eq(debtSummary.debt.groups.size(),0);eq(debtSummary.debt.types.size(),2);
        eq(debtSummary.debt.oldestBalanceDate,d("2027-01-06"));eq(debtSummary.debt.newestBalanceDate,d("2027-01-08"));
        eq(debtSummary.months.get(0).plannedExpenses,jan.plannedExpenses);
        FinancialReport.Snapshot debtDetail=FinancialReport.build(debts,YearMonth.of(2027,1),YearMonth.of(2027,1),d("2027-01-08"),false,true,true);
        eq(debtDetail.debt.details.size(),2);eq(debtDetail.debt.groups.size(),2);
        bad(()->FinancialReport.build(debts,YearMonth.of(2027,1),YearMonth.of(2027,1),d("2027-01-08"),false,false,true));
        System.out.println("Financial report checks passed");
    }
}
