package com.prismtv.launcher.data.media

/**
 * Server answers for the media server tests. Jellyfin (10.10.7) and Emby (4.10.2) are real answers from
 * test servers holding a part-watched movie and episode; the Plex ones follow plex.tv's and Plex Media
 * Server's JSON.
 */
object MediaFixtures {
    val JellyfinResume = """{"Items":[{"Name":"Prism Test Show S01E02","ServerId":"935d583afb044d588c3e7246ff441cc9","Id":"0d97aecee56b8bab41c413dbf94ac0fb","Container":"mkv","ChannelId":null,"RunTimeTicks":2400230000,"IndexNumber":2,"ParentIndexNumber":1,"IsFolder":false,"Type":"Episode","UserData":{"PlayedPercentage":24.99760439624536,"PlaybackPositionTicks":600000000,"PlayCount":1,"IsFavorite":false,"LastPlayedDate":"2026-11-27T14:42:10.442832Z","Played":false,"Key":"53aadb2c-9396-13f0-b406-8f6c935774ef001002","ItemId":"00000000000000000000000000000000"},"SeriesName":"Prism Test Show","SeriesId":"53aadb2c939613f0b4068f6c935774ef","SeasonId":"c6d1bbe3c9aea996f1ad2822c027e51c","SeasonName":"Season 1","VideoType":"VideoFile","ImageTags":{"Primary":"32d0a130eb8f2b51f47d3573b3c98985"},"BackdropImageTags":[],"ImageBlurHashes":{"Primary":{"32d0a130eb8f2b51f47d3573b3c98985":"WlGl3T.iw}+JE,OD-.c5sD=MpIpGays;W.R%RjWBt8ahjuSgf+jI"}},"LocationType":"FileSystem","MediaType":"Video"},{"Name":"Big Test Movie (2024)","ServerId":"935d583afb044d588c3e7246ff441cc9","Id":"cae78a1dc6928c750ef4e7f69cd41df6","Container":"mkv","ChannelId":null,"RunTimeTicks":3000230000,"ProductionYear":2024,"IsFolder":false,"Type":"Movie","UserData":{"PlayedPercentage":39.99693356842642,"PlaybackPositionTicks":1200000000,"PlayCount":2,"IsFavorite":false,"LastPlayedDate":"2026-11-27T14:42:10.4192426Z","Played":false,"Key":"cae78a1d-c692-8c75-0ef4-e7f69cd41df6","ItemId":"00000000000000000000000000000000"},"VideoType":"VideoFile","ImageTags":{"Primary":"9e0ec4610ea82167e5be728b756bbd5d"},"BackdropImageTags":[],"ImageBlurHashes":{"Primary":{"9e0ec4610ea82167e5be728b756bbd5d":"W~L4?1;GkPz6iP^IxuoHj=nUafsmbIW-bEjcWXa#xun#bGaPayoc"}},"LocationType":"FileSystem","MediaType":"Video"}],"TotalRecordCount":2,"StartIndex":0}"""

    val EmbyResume = """{"Items":[{"Name":"Prism Test Show S01E02","ServerId":"0ced2ee156f04926a9d119199ba001ba","Id":"11","RunTimeTicks":2400230000,"IndexNumber":2,"ParentIndexNumber":1,"IsFolder":false,"Type":"Episode","UserData":{"PlayedPercentage":24.99760439624536,"PlaybackPositionTicks":600000000,"PlayCount":0,"IsFavorite":false,"Played":false},"SeriesName":"Prism Test Show","SeriesId":"9","SeasonId":"10","SeasonName":"Season 1","ImageTags":{},"BackdropImageTags":[],"MediaType":"Video"},{"Name":"Big Test Movie","ServerId":"0ced2ee156f04926a9d119199ba001ba","Id":"8","RunTimeTicks":3000230000,"ProductionYear":2024,"IsFolder":false,"Type":"Movie","UserData":{"PlayedPercentage":39.99693356842642,"PlaybackPositionTicks":1200000000,"PlayCount":0,"IsFavorite":false,"Played":false},"ImageTags":{},"BackdropImageTags":[],"MediaType":"Video"}],"TotalRecordCount":2}"""

    val PlexResources = """[
      {"name":"Phoenix","product":"Plex Media Server","provides":"server","clientIdentifier":"0123456789abcdef0123456789abcdef01234567",
       "accessToken":"server-token","owned":true,
       "connections":[
         {"protocol":"https","address":"203.0.113.7","port":32400,"uri":"https://203-0-113-7.abc.plex.direct:32400","local":false,"relay":false},
         {"protocol":"https","address":"138.68.0.1","port":8443,"uri":"https://138-68-0-1.abc.plex.direct:8443","local":false,"relay":true},
         {"protocol":"https","address":"192.168.1.50","port":32400,"uri":"https://192-168-1-50.abc.plex.direct:32400","local":true,"relay":false}
       ]},
      {"name":"Living Room","product":"Plex for Android (TV)","provides":"player,pubsub-player","clientIdentifier":"player1","connections":[]}
    ]"""

    val PlexContinue = """{"MediaContainer":{"size":2,"Metadata":[
      {"ratingKey":"5173","key":"/library/metadata/5173","type":"episode","title":"The Long Night","grandparentTitle":"Prism Test Show",
       "parentIndex":2,"index":3,"summary":"Episode summary.","thumb":"/library/metadata/5173/thumb/1700000000",
       "grandparentArt":"/library/metadata/5100/art/1700000000","viewOffset":1500000,"duration":3000000,"lastViewedAt":1764000000},
      {"ratingKey":"4021","key":"/library/metadata/4021","type":"movie","title":"Big Test Movie","year":2024,
       "art":"/library/metadata/4021/art/1700000001","thumb":"/library/metadata/4021/thumb/1700000001","duration":6000000,"lastViewedAt":1763000000}
    ]}}"""

    val PlexWatchlist = """{"MediaContainer":{"size":1,"Metadata":[
      {"ratingKey":"5d776b59ad5437001f79c6f8","guid":"plex://movie/5d776b59ad5437001f79c6f8","type":"movie","title":"Arrival","year":2016,
       "slug":"arrival","art":"https://metadata-static.plex.tv/art.jpg","thumb":"https://metadata-static.plex.tv/thumb.jpg"}
    ]}}"""
}
