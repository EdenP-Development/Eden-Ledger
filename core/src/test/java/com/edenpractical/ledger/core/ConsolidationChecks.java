package com.edenpractical.ledger.core;
import java.util.*;
import static com.edenpractical.ledger.core.Ledger.*;
import static com.edenpractical.ledger.core.LedgerChecks.*;
public final class ConsolidationChecks {
    public static void run(){
        Debt card=new Debt("c","Card",DebtType.CREDIT_CARD,"Cards",100000,d("2026-01-01"),null,null,null,null,null);
        Debt car=new Debt("v","Vehicle",DebtType.VEHICLE,"Vehicles",200000,d("2026-01-01"),null,null,null,null,null);
        var zero=Consolidation.compare(List.of(card),0,10,1000,false,12000L,120000L);
        eq(zero.monthly,10000L);eq(zero.lastPayment,10000L);eq(zero.totalOutlay,101000L);eq(zero.interest,0L);
        eq(zero.monthlyDifference,2000L);eq(zero.totalDifference,19000L);eq(zero.paymentCount,10);
        var financed=Consolidation.compare(List.of(card),0,10,1000,true,null,null);
        eq(financed.financed,101000L);eq(financed.monthly,10100L);eq(financed.totalOutlay,101000L);eq(financed.monthlyDifference,null);
        var rate=Consolidation.compare(List.of(card),1200,12,0,false,null,null);
        eq(rate.monthly,8885L);eq(rate.paymentCount,12);eq(rate.totalOutlay,100000L+rate.interest);
        eq(Consolidation.compare(List.of(card,car),0,1,0,false,null,null).balance,300000L);
        eq(card.balanceCents,100000L);eq(car.balanceCents,200000L);
        bad(()->Consolidation.compare(List.of(card,card),0,12,0,false,null,null));
        bad(()->Consolidation.compare(List.of(),0,12,0,false,null,null));
        bad(()->Consolidation.compare(List.of(card),-1,12,0,false,null,null));
        bad(()->Consolidation.compare(List.of(card),0,361,0,false,null,null));
        bad(()->Consolidation.compare(List.of(card),0,1,-1,false,null,null));
    }
}
