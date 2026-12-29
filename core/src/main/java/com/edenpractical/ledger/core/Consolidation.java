package com.edenpractical.ledger.core;

import java.math.*;
import java.util.*;
import com.edenpractical.ledger.core.Ledger.Debt;

/** Hypothetical fixed-rate monthly loan, calculated entirely in cents. Never mutates a plan. */
public final class Consolidation {
    private Consolidation(){}
    public static final class Result {
        public final long balance, financed, fee, monthly, lastPayment, interest, totalOutlay;
        public final int paymentCount;
        public final Long monthlyDifference, totalDifference;
        private Result(long balance,long financed,long fee,long monthly,long lastPayment,long interest,long totalOutlay,int paymentCount,Long monthlyDifference,Long totalDifference){
            this.balance=balance;this.financed=financed;this.fee=fee;this.monthly=monthly;this.lastPayment=lastPayment;
            this.interest=interest;this.totalOutlay=totalOutlay;this.paymentCount=paymentCount;this.monthlyDifference=monthlyDifference;this.totalDifference=totalDifference;
        }
    }
    public static Result compare(List<Debt> selected,int annualRateBps,int months,long fee,boolean financeFee,Long currentMonthly,Long currentTotal){
        if(selected==null||selected.isEmpty()||selected.size()>200||annualRateBps<0||annualRateBps>100000||months<1||months>360||fee<0||fee>Ledger.MAX_CENTS||
            (currentMonthly!=null&&(currentMonthly<0||currentMonthly>100_000_000_000_000L))||(currentTotal!=null&&(currentTotal<0||currentTotal>100_000_000_000_000L)))
            throw new IllegalArgumentException("Invalid loan terms");
        Set<String> ids=new HashSet<>();long balance=0;
        for(Debt debt:selected){
            if(debt==null||debt.balanceCents<=0||!ids.add(debt.id))throw new IllegalArgumentException("Select distinct outstanding accounts");
            balance+=debt.balanceCents;
        }
        long financed=balance+(financeFee?fee:0);
        MathContext mc=MathContext.DECIMAL128;
        BigDecimal rate=BigDecimal.valueOf(annualRateBps).divide(BigDecimal.valueOf(120000),mc);
        BigDecimal principal=BigDecimal.valueOf(financed);
        BigDecimal payment=rate.signum()==0?principal.divide(BigDecimal.valueOf(months),mc):
            principal.multiply(rate,mc).divide(BigDecimal.ONE.subtract(BigDecimal.ONE.divide(BigDecimal.ONE.add(rate).pow(months,mc),mc),mc),mc);
        long regular=payment.setScale(0,RoundingMode.CEILING).longValueExact();
        long remaining=financed,total=0,interest=0,last=0;int count=0;
        for(int m=1;m<=months&&remaining>0;m++){
            long accrued=BigDecimal.valueOf(remaining).multiply(rate,mc).setScale(0,RoundingMode.HALF_UP).longValueExact();
            long due=remaining+accrued;
            last=m==months?due:Math.min(regular,due);
            interest+=accrued;total+=last;remaining=due-last;count++;
        }
        long outlay=total+(financeFee?0:fee);
        return new Result(balance,financed,fee,regular,last,interest,outlay,count,
            currentMonthly==null?null:currentMonthly-regular,currentTotal==null?null:currentTotal-outlay);
    }
}
