package com.foxcloud.tiodonghua

import com.lagradost.cloudstream3.plugins.BasePlugin
import com.lagradost.cloudstream3.plugins.CloudstreamPlugin

@CloudstreamPlugin
class TioDonghuaPlugin : BasePlugin() {
    override fun load() {
        registerMainAPI(TioDonghuaProvider())
    }
}
