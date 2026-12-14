package com.foxcloud.hentaitk

import com.lagradost.cloudstream3.plugins.BasePlugin
import com.lagradost.cloudstream3.plugins.CloudstreamPlugin

@CloudstreamPlugin
class HentaiTKPlugin : BasePlugin() {
    override fun load() {
        registerMainAPI(HentaiTKProvider())
    }
}
