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
    fun noisyRouterLinesAreNotStatusLines() {
        assertFalse(
            ProotCommand.isRelevantRouterLine("[12:27:07] [AUTH] Invalid API key (requireApiKey=true)")
        )
        assertFalse(ProotCommand.isRelevantRouterLine("No tray icon, the server keeps running."))
        assertTrue(ProotCommand.isRelevantRouterLine("Dashboard: http://127.0.0.1:20128"))
        assertTrue(ProotCommand.isRelevantRouterLine("Error: listen EADDRINUSE 127.0.0.1:20128"))
    }

    @Test
    fun authErrorGetsDashboardGuidance() {
        val guided = ClaudeSessions.withDashboardGuidance("API Error: 401 Invalid API key")
        assertTrue(guided.contains("CLI Tools, Claude Code, Apply"))
        val plain = ClaudeSessions.withDashboardGuidance("jaringan putus")
        assertTrue(plain == "jaringan putus")
    }
}
