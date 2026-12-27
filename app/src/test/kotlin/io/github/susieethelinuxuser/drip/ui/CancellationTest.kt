package io.github.susieethelinuxuser.drip.ui

import io.github.susieethelinuxuser.drip.core.Brands
import io.github.susieethelinuxuser.drip.core.CancelSteps
import io.github.susieethelinuxuser.drip.core.LinkType
import io.github.susieethelinuxuser.drip.core.Period
import io.github.susieethelinuxuser.drip.core.isWebLink
import io.github.susieethelinuxuser.drip.data.Seller
import io.github.susieethelinuxuser.drip.data.Status
import io.github.susieethelinuxuser.drip.data.SubscriptionRow
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CancellationTest {
    private val row = SubscriptionRow(
        name = "Test Gym", brandId = null, merchantKey = "PRIVATE", minor = 12345, currency = "PLN",
        period = Period.MONTHLY, anchor = LocalDate.of(2026, 12, 27), billingDay = 27,
        anchorPaid = true, status = Status.ACTIVE, email = "test@example.org", cancelNote = "Private note",
    )

    @Test fun destinationsMatchThePage() {
        assertNull(row.cancellation().page)
        assertEquals(LinkType.DIRECT, row.copy(brandId = "netflix").cancellation().page!!.type)
        assertEquals(LinkType.NEEDS_STEPS, row.copy(brandId = "spotify").cancellation().page!!.type)
        for (page in Brands.all.mapNotNull { it.cancelPage }) {
            page.url?.let { assertTrue(it, isWebLink(it)) }
            if (page.type == LinkType.DIRECT) assertTrue(page.url != null)
            if (page.steps != CancelSteps.UNVERIFIED) assertTrue(isWebLink(page.steps.helpUrl!!))
        }
    }

    @Test fun storeOverridesServiceAndPersonalLink() {
        val known = row.copy(brandId = "netflix", boughtThrough = Seller.WEBSITE.id)
        assertEquals(CancelSteps.NETFLIX, known.cancellation().page!!.steps)
        val custom = known.copy(cancelLink = "https://example.org/cancel")
        assertEquals(custom.cancelLink, custom.cancellation().page!!.url)
        assertEquals(LinkType.NEEDS_STEPS, custom.cancellation().page!!.type)
        val play = custom.copy(boughtThrough = Seller.GOOGLE_PLAY.id).cancellation().page!!
        assertEquals("https://play.google.com/store/account/subscriptions", play.url)
        assertEquals(CancelSteps.GOOGLEPLAY, play.steps)
        assertEquals(CancelSteps.APPLE, custom.copy(boughtThrough = Seller.APPLE.id).cancellation().page!!.steps)
    }

    @Test fun onlyWebLinksWithAHost() {
        for (link in listOf("https://example.org", "HTTP://example.org:8080/a?b=1#c")) assertTrue(link, isWebLink(link))
        for (link in listOf("", "example.org", "https:", "https:///path", "file:///a", "intent://a",
            "javascript:alert(1)", "https://bad host", "https://a@b", "https://example.org:99999")) {
            assertFalse(link, isWebLink(link))
            assertNull(row.copy(cancelLink = link).cancellation().page)
        }
    }

    @Test fun reportsOnlyUseAnExactCatalogueName() {
        val base = "https://github.com/SusieeTheLinuxUser/drip/issues/new"
        assertEquals("$base/choose", ISSUE_CHOOSER)
        val blank = "$base?template=cancel-link.yml"
        val private = row.copy(cancelLink = "https://example.org/?account=1234")
        assertEquals(blank, private.cancelReport())
        assertEquals(blank, private.copy(brandId = "netflix").cancelReport())
        assertEquals(blank, private.copy(name = "Netflix").cancelReport())
        assertEquals("$blank&service=Netflix", private.copy(brandId = "netflix", name = "Netflix").cancelReport())
        assertEquals("$blank&service=Disney%2B", private.copy(brandId = "disneyplus", name = "Disney+").cancelReport())
    }
}
