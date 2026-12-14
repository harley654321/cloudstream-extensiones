package com.foxcloud.hentaila

import com.lagradost.cloudstream3.plugins.BasePlugin
import com.lagradost.cloudstream3.plugins.CloudstreamPlugin

@CloudstreamPlugin
class HentaiLAPlugin : BasePlugin() {
    override fun load() {
        registerMainAPI(HentaiLAProvider())
    }
}
