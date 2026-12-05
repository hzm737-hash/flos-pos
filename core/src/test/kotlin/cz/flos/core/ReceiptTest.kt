package cz.flos.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime

class ReceiptTest {
    private val business = BusinessInfo(
        name = "Kavárna Flos",
        addressLines = listOf("Václavské nám. 1", "110 00 Praha 1"),
        ico = "12345678",
        dic = "CZ12345678",
        vatPayer = true,
    )
    private val cart = Cart().add(1, "Espresso", 5900, VatRate.REDUCED, 2.0).add(2, "Croissant", 4550, VatRate.REDUCED)
    private val receipt = Receipt(
        number = "2025-000001",
        createdAt = LocalDateTime.of(2025, 3, 1, 9, 30),
        cashier = "Hazem",
        cart = cart,
        payment = PaymentMethod.QR_TRANSFER,
        qr = QrPlatba(iban = "CZ6508000000192000145399", amount = cart.total, variableSymbol = "2025000001"),
    )

    @Test fun linesFitPaperWidth() {
        val blocks = ReceiptLayout(32).layout(business, receipt)
        blocks.filterIsInstance<ReceiptBlock.Line>().filterNot { it.large }.forEach {
            assertTrue("too long: '${it.text}'", it.text.length <= 32)
        }
        val text = ReceiptLayout.toPlainText(blocks, 32)
        assertTrue(text.contains("CELKEM"))
        assertTrue(text.contains("[QR] SPD*1.0*ACC:CZ6508000000192000145399*AM:163.50"))
    }

    @Test fun preBillIsMarkedAsNotATaxDocument() {
        val r = receipt.copy(kind = DocumentKind.PRE_BILL, note = "Stůl 4", eet = EetReceiptInfo(202, "POKL-1", null))
        val text = ReceiptLayout.toPlainText(ReceiptLayout(32).layout(business, r), 32)
        assertTrue(text.contains("PŘEDBĚŽNÝ ÚČET"))
        assertTrue(text.contains("Není daňový doklad"))
        assertTrue(text.contains("Stůl 4"))
        // No receipt number, payment method or EET data on a check print; the QR Platba for the amount is there.
        assertTrue(!text.contains("Číslo:") && !text.lines().any { it.startsWith("Platba") } && !text.contains("Evidenční"))
        assertTrue(text.contains("QR Platba") && text.contains("[QR] SPD*1.0*ACC:CZ6508000000192000145399*AM:163.50"))
        assertTrue(text.contains("VS: 2025000001"))
        // Without a bank account there is no QR.
        val plain = ReceiptLayout.toPlainText(ReceiptLayout(32).layout(business, r.copy(qr = null)), 32)
        assertTrue(!plain.contains("[QR]") && !plain.contains("QR Platba"))
    }

    @Test fun orderTicketShowsNumberAndUnpaid() {
        val r = receipt.copy(number = "12", kind = DocumentKind.ORDER, note = "Novákova 5, Brno")
        val text = ReceiptLayout.toPlainText(ReceiptLayout(32).layout(business, r), 32)
        assertTrue(text.contains("OBJEDNÁVKA č. 12"))
        assertTrue(text.contains("NEZAPLACENO"))
        assertTrue(text.contains("Novákova 5, Brno"))
    }

    @Test fun orderTicketCarriesQrPaymentOnlyWhenGiven() {
        val qr = QrPlatba(iban = "CZ6508000000192000145399", amount = cart.total, variableSymbol = "57")
        val withQr = ReceiptLayout.toPlainText(ReceiptLayout(32).layout(business, receipt.copy(number = "12", kind = DocumentKind.ORDER, qr = qr)), 32)
        assertTrue(withQr.contains("NEZAPLACENO"))
        assertTrue(withQr.contains("QR Platba"))
        assertTrue(withQr.contains("*X-VS:57"))
        assertTrue(withQr.contains("VS: 57"))
        val without = ReceiptLayout.toPlainText(ReceiptLayout(32).layout(business, receipt.copy(number = "12", kind = DocumentKind.ORDER, qr = null)), 32)
        assertTrue(!without.contains("QR Platba"))
    }

    @Test fun invoicePaymentIsNotRecordedInEet() {
        assertTrue(PaymentMethod.entries.filter { !it.eet } == listOf(PaymentMethod.INVOICE))
    }

    @Test fun eetBlockWrapsPok() {
        val r = receipt.copy(eet = EetReceiptInfo(202, "POKL-1", "a1b2c3d4-0000-4abc-8def-0123456789ab-ff", test = true))
        val blocks = ReceiptLayout(32).layout(business, r)
        val text = ReceiptLayout.toPlainText(blocks, 32)
        assertTrue(text.contains("POK: (TEST)"))
        val bytes = String(EscPosEncoder(PaperWidth.MM58).encode(blocks), Charsets.ISO_8859_1)
        assertTrue(bytes.contains("a1b2c3d4-0000-4abc-8def-0123456789ab-ff".take(32)))
        val offline = ReceiptLayout.toPlainText(ReceiptLayout(32).layout(business, receipt.copy(eet = EetReceiptInfo(202, "P1", null))), 32)
        assertTrue(offline.contains("dodatečně"))
    }

    @Test fun cashRoundingAndChange() {
        val r = receipt.copy(payment = PaymentMethod.CASH, qr = null, cashGiven = 20000)
        assertEquals(16350L, r.total)
        assertEquals(16400L, r.cashDue)
        assertEquals(50L, r.rounding)
        assertEquals(3600L, r.change)
    }

    @Test fun escPosContainsRasterQr() {
        val blocks = ReceiptLayout(32).layout(business, receipt)
        val bytes = EscPosEncoder(PaperWidth.MM58).encode(blocks)
        val s = bytes.toList()
        // GS v 0 raster command in 2×2 mode; half the paper and the blank right margin is cropped, so at most 24 bytes wide
        val idx = s.windowed(4).indexOfFirst { it == listOf<Byte>(0x1D, 0x76, 0x30, 3) }
        assertTrue(idx > 0)
        assertTrue(bytes[idx + 4] in 10..24)
        // ASCII mode never sends bytes above 0x7F as text
        assertEquals(0x1B.toByte(), bytes[0])
    }

    @Test fun qrImageIsCentredAndSquare() {
        val enc = EscPosEncoder(PaperWidth.MM58)
        val img = enc.qrImage(QrPlatba.qrMatrix("SPD*1.0*ACC:CZ6508000000192000145399*CC:CZK"))
        assertEquals(384, img[0].size)
        assertTrue(img.size in 200..384)
    }

    @Test fun nativeQrIsShortAndPictureIsCropped() {
        val content = "SPD*1.0*ACC:CZ6508000000192000145399*AM:100.00*CC:CZK"
        val blocks = listOf(ReceiptBlock.Qr(content))
        val picture = EscPosEncoder(PaperWidth.MM80).encode(blocks)
        val native = EscPosEncoder(PaperWidth.MM80, nativeQr = true).encode(blocks)
        assertTrue("native QR is small: ${native.size}", native.size < 200)
        assertTrue(String(native, Charsets.US_ASCII).contains(content))
        // The picture no longer carries the blank right margin: under 576 dots wide.
        val gs = picture.indices.first { picture[it] == 0x1D.toByte() && picture[it + 1] == 'v'.code.toByte() }
        val widthBytes = (picture[gs + 4].toInt() and 0xFF) + (picture[gs + 5].toInt() and 0xFF) * 256
        assertTrue("width $widthBytes", widthBytes < 72)
    }

    @Test fun qrPictureIsHalfSizeAndDoubledByPrinter() {
        val content = "SPD*1.0*ACC:CZ6508000000192000145399*AM:100.00*CC:CZK"
        val m = QrPlatba.qrMatrix(content)
        for (paper in PaperWidth.entries) {
            val enc = EscPosEncoder(paper)
            val full = enc.qrImage(m)
            val half = enc.qrImage(m, half = true)
            // Printed at 2×, the code keeps about the same size and never exceeds the paper.
            assertTrue("${paper.mm}: ${half.size * 2} vs ${full.size}", half.size * 2 in (full.size * 8 / 10)..paper.dots)
            val bytes = enc.encode(listOf(ReceiptBlock.Qr(content)))
            val gs = bytes.indices.first { bytes[it] == 0x1D.toByte() && bytes[it + 1] == 'v'.code.toByte() }
            assertEquals("mode 3 = double width and height", 3, bytes[gs + 3].toInt())
            // A quarter of the data the full-size picture needed.
            assertTrue("${paper.mm}: ${bytes.size} bytes", bytes.size < full.size * paper.dots / 8 / 3)
        }
    }

    @Test fun dailyReport() {
        val sales = listOf(
            SaleSummary(10000, PaymentMethod.CASH, listOf(Vat.split(10000, VatRate.REDUCED))),
            SaleSummary(12100, PaymentMethod.CARD, listOf(Vat.split(12100, VatRate.STANDARD)), tip = 900),
            SaleSummary(5000, PaymentMethod.CASH, listOf(Vat.split(5000, VatRate.REDUCED)), cancelled = true, tip = 500),
        )
        val r = DailyReport.of(java.time.LocalDate.of(2025, 3, 1), sales)
        assertEquals(2, r.receiptCount)
        assertEquals(1, r.cancelledCount)
        assertEquals(22100L, r.total)
        assertEquals(10000L, r.byPayment[PaymentMethod.CASH])
        // Tips are reported on their own line and never enter the VAT base.
        assertEquals(900L, r.tips)
        assertEquals(22100L, r.byVat.sumOf { it.gross })
        val text = ReceiptLayout.toPlainText(r.layout(BusinessInfo("Flos", ico = "1", vatPayer = true), 32), 32)
        assertTrue(text, text.contains("Spropitné (mimo DPH)"))
    }
}
