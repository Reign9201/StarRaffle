package com.starraffle.shared.sync

object LanProtocol {
    const val DEFAULT_PORT = 8792
    const val NSD_SERVICE_TYPE = "_starraffle._tcp."
    const val NSD_SERVICE_PREFIX = "StarRaffleTV"
    const val HEADER_TOKEN = "X-StarRaffle-Token"

    const val PATH_INFO = "/api/info"
    const val PATH_PAIR = "/api/pair"
    const val PATH_STATE = "/api/state"
    const val PATH_SYNC = "/api/sync"
    const val PATH_GRANT = "/api/grant"
    const val PATH_REDEEM = "/api/redeem"
    const val PATH_SETTLE = "/api/settle"
    const val PATH_CONFIG = "/api/config"
    const val PATH_WEBDAV = "/api/webdav"
}
