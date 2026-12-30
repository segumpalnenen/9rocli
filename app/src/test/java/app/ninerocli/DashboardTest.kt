package app.ninerocli

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DashboardTest {

    @Test
    fun localDashboardUrlsStayInWebView() {
        assertTrue(isLocalDashboardUrl("http://127.0.0.1:20128/dashboard"))
        assertTrue(isLocalDashboardUrl("http://localhost:20128/login"))
        assertTrue(isLocalDashboardUrl("http://[::1]:20128/dashboard"))
    }

    @Test
    fun externalUrlsLeaveWebView() {
        assertFalse(isLocalDashboardUrl("https://accounts.google.com/oauth"))
        assertFalse(isLocalDashboardUrl("http://192.168.1.15:20128/dashboard"))
        assertFalse(isLocalDashboardUrl("http://127.0.0.1.evil.example/dashboard"))
        assertFalse(isLocalDashboardUrl(""))
        assertFalse(isLocalDashboardUrl(null))
    }

    @Test
    fun dashboardLogUrlsAreTruncated() {
        val longUrl = "https://www.google-analytics.com/g/collect?" + "x".repeat(300)
        val truncated = truncateDashboardLogUrl(longUrl)
        assertTrue(truncated.length == DASHBOARD_LOG_URL_MAX + 3)
        assertTrue(truncated.endsWith("..."))
        assertTrue(truncateDashboardLogUrl("http://127.0.0.1:20128/dashboard") ==
            "http://127.0.0.1:20128/dashboard")
        assertTrue(truncateDashboardLogUrl(null) == "")
    }

    @Test
    fun trackerUrlsAreNotLogged() {
        assertTrue(isTrackerUrl("https://www.google-analytics.com/g/collect?v=2"))
        assertTrue(isTrackerUrl("https://www.googletagmanager.com/gtag/js"))
        assertTrue(isTrackerUrl("https://connect.facebook.net/en_US/fbevents.js"))
        assertFalse(isTrackerUrl("http://127.0.0.1:20128/dashboard"))
        assertFalse(isTrackerUrl("https://accounts.google.com/oauth"))
        assertFalse(isTrackerUrl("https://google-analytics.com.evil.example/x"))
        assertFalse(isTrackerUrl(null))
    }

    @Test
    fun dashboardUserAgentIsMobileChrome() {
        assertTrue(DASHBOARD_USER_AGENT.contains("Android"))
        assertTrue(DASHBOARD_USER_AGENT.contains("Mobile Safari"))
        assertFalse(DASHBOARD_USER_AGENT.contains("; wv"))
        assertFalse(DASHBOARD_USER_AGENT.contains("X11"))
    }

    @Test
    fun domProbeCollectsLayoutFacts() {
        assertTrue(DASHBOARD_DOM_PROBE.contains("document.title"))
        assertTrue(DASHBOARD_DOM_PROBE.contains("window.innerWidth"))
        assertTrue(DASHBOARD_DOM_PROBE.contains("textLength"))
        assertTrue(DASHBOARD_DOM_PROBE.contains("substring(0,200)"))
        assertTrue(DASHBOARD_DOM_PROBE.contains("scrollHeight"))
        assertTrue(DASHBOARD_DOM_PROBE.contains("bodyElements"))
        assertTrue(DASHBOARD_DOM_PROBE.contains("bodyRect"))
        assertTrue(DASHBOARD_DOM_PROBE.contains("firstVisible"))
        assertTrue(DASHBOARD_DOM_PROBE.contains("scrollWidth"))
    }

    @Test
    fun viewportFixForcesDeviceWidth() {
        assertTrue(DASHBOARD_VIEWPORT_FIX.contains("width=device-width, initial-scale=1"))
        assertTrue(DASHBOARD_VIEWPORT_FIX.contains("window.scrollTo(0,0)"))
    }

    @Test
    fun authErrorGetsDashboardGuidance() {
        val guided = ClaudeSessions.withDashboardGuidance("API Error: 401 Invalid API key")
        assertTrue(guided.contains("CLI Tools, Claude Code, Apply"))
        val plain = ClaudeSessions.withDashboardGuidance("jaringan putus")
        assertTrue(plain == "jaringan putus")
    }
}
