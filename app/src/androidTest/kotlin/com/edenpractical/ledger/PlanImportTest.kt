package com.edenpractical.ledger

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.edenpractical.ledger.core.Ledger.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayInputStream
import java.time.LocalDate

@RunWith(AndroidJUnit4::class)
class PlanImportTest {
    private fun document(rows:String)="{\"format\":\"eden-ledger-import\",\"version\":1,\"currency\":\"USD\",\"entries\":["+rows+"]}"
    private fun row(id:String,name:String="Fictional income",amount:String="12345",date:String="\"2027-01-07\"")=
        "{\"id\":\"$id\",\"name\":\"$name\",\"direction\":\"INCOME\",\"amountCents\":$amount,\"date\":$date,\"repeat\":\"WEEKLY\",\"estimated\":true}"
    private fun blank()=Plan(LocalDate.parse("2027-01-01"),null,emptyList())

    @Test fun previewAddOnlyAndUnknowns(){
        val first=previewImport(document(row("fixture-one")+","+row("unknown",amount="null")+","+row("other",name="Missing date",date="null")),blank())
        assertEquals(1,first.ready.size);assertEquals(3,first.rows.size)
        assertEquals(12345L,first.ready.single().entry!!.cents)
        assertEquals(2,first.rows.count{it.entry==null})
        val merged=Plan(blank().openingDate,null,first.ready.mapNotNull{it.entry})
        val repeat=previewImport(document(row("fixture-one")+","+row("another-id")),merged)
        assertEquals(0,repeat.ready.size);assertEquals(1,merged.entries.size)
    }
    @Test fun paymentLinksAreReviewedAndValidated(){
        val valid=org.json.JSONObject(row("fixture-link","Fictional bill")).put("direction","EXPENSE").put("paymentUrl","https://payments.example.com/pay").put("paymentAppPackage","com.example.billing")
        val ready=previewImport(document(valid.toString()),blank()).ready.single().entry!!
        assertEquals("https://payments.example.com/pay",ready.paymentUrl)
        assertEquals("com.example.billing",ready.paymentAppPackage)
        assertTrue(previewImport(document(valid.put("paymentAppPackage","intent://example").toString()),blank()).ready.isEmpty())
        valid.put("paymentAppPackage","com.example.billing")
        assertTrue(previewImport(document(valid.put("paymentUrl","http://example.com").toString()),blank()).ready.isEmpty())
        assertTrue(previewImport(document(valid.put("paymentUrl","https://example.com/pay?token=123").toString()),blank()).ready.isEmpty())
    }
    @Test fun duplicateAndMalformedRowsAreBlocked(){
        val duplicate=previewImport(document(row("same")+","+row("same",name="Other")),blank())
        assertTrue(duplicate.ready.isEmpty())
        assertTrue(previewImport(document(row("negative",amount="-1")+","+row("decimal",amount="1.5")),blank()).ready.isEmpty())
        try {previewImport("{\"format\":\"unknown\"}",blank());fail("Expected rejection")}catch(_:Exception){}
        try {readImportText(ByteArrayInputStream(ByteArray(MAX_IMPORT_BYTES+1)));fail("Expected rejection")}catch(_:IllegalArgumentException){}
    }
}
