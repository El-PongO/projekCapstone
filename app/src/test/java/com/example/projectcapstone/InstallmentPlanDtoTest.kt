package com.example.projectcapstone

import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

class InstallmentPlanDtoTest {
    @Test
    fun invoiceDetailReadsInstallmentSchedule() {
        val adapter = Moshi.Builder().add(KotlinJsonAdapterFactory()).build().adapter(InvoiceDetailDto::class.java)
        val detail = adapter.fromJson(
            """{"invoice":{"id":1},"paidAmount":25,"installmentPlan":{"id":2,"months":2,"installments":[{"id":3,"installment_number":1,"due_date":"2026-01-31","amount":"50.00","paid_amount":25,"status":"partial"}]}}"""
        )
        val plan = detail?.installmentPlan
        assertNotNull(plan)
        assertEquals(2, plan?.months)
        assertEquals("2026-01-31", plan?.installments?.first()?.dueDate)
        assertEquals(50.0, plan!!.installments.first().amount, 0.0)
        assertEquals(25.0, plan.installments.first().paidAmount, 0.0)
    }
}
