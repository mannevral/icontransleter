package com.beforov.zthconverter.logic

object KnownAppMappings {
    // Соответствие имени приложения и списка ComponentInfo
    val MAPPINGS = mapOf(
        "calculator" to listOf(
            "com.google.android.calculator/com.android.calculator2.Calculator",
            "com.android.calculator2/com.android.calculator2.Calculator",
            "com.sec.android.app.popupcalculator/com.sec.android.app.popupcalculator.Calculator",
            "com.miui.calculator/com.miui.calculator.cal.CalculatorActivity",
            "com.transsion.calculator/com.transsion.calculator.Calculator"
        ),
        "camera" to listOf(
            "com.google.android.GoogleCamera/com.android.camera.CameraLauncher",
            "com.android.camera/com.android.camera.Camera",
            "com.sec.android.app.camera/com.sec.android.app.camera.Camera",
            "com.huawei.camera/com.huawei.camera",
            "com.transsion.camera/com.transsion.camera.Camera"
        ),
        "chrome" to listOf(
            "com.android.chrome/com.google.android.apps.chrome.Main"
        ),
        "clock" to listOf(
            "com.google.android.deskclock/com.android.deskclock.DeskClock",
            "com.android.deskclock/com.android.deskclock.DeskClock",
            "com.sec.android.app.clockpackage/com.sec.android.app.clockpackage.ClockPackage"
        ),
        "compass" to listOf(
            "com.transsion.compass/com.transsion.compass.CompassActivity",
            "com.google.android.apps.compass/com.google.android.apps.compass.CompassActivity",
            "com.miui.compass/com.miui.compass.CompassActivity"
        ),
        "contacts" to listOf(
            "com.google.android.contacts/com.android.contacts.activities.PeopleActivity",
            "com.android.contacts/com.android.contacts.DialtactsContactsEntryActivity",
            "com.sec.android.app.contacts/com.sec.android.app.contacts.ContactsEntryActivity"
        ),
        "facebook" to listOf(
            "com.facebook.katana/com.facebook.katana.LoginActivity",
            "com.facebook.lite/com.facebook.lite.MainActivity"
        ),
        "gallery" to listOf(
            "com.google.android.apps.photos/com.google.android.apps.photos.home.HomeActivity",
            "com.android.gallery3d/com.android.gallery3d.app.GalleryActivity",
            "com.sec.android.gallery3d/com.sec.android.gallery3d.app.GalleryActivity",
            "com.gallery20/com.gallery20.HomeActivity"
        ),
        "gmail" to listOf(
            "com.google.android.gm/com.google.android.gm.ConversationListActivityGmail"
        ),
        "googledrive" to listOf(
            "com.google.android.apps.docs/com.google.android.apps.docs.app.NewMainProxyActivity"
        ),
        "googlemaps" to listOf(
            "com.google.android.apps.maps/com.google.android.maps.MapsActivity"
        ),
        "googlephotos" to listOf(
            "com.google.android.apps.photos/com.google.android.apps.photos.home.HomeActivity"
        ),
        "googlesearch" to listOf(
            "com.google.android.googlequicksearchbox/com.google.android.googlequicksearchbox.SearchActivity"
        ),
        "instagram" to listOf(
            "com.instagram.android/com.instagram.mainactivity.MainActivity",
            "com.instagram.android/com.instagram.android.activity.MainTabActivity"
        ),
        "messenger" to listOf(
            "com.facebook.orca/com.facebook.orca.auth.StartScreenActivity",
            "com.facebook.mlite/com.facebook.mlite.MainActivity"
        ),
        "notes" to listOf(
            "com.google.android.keep/com.google.android.keep.activities.BrowseActivity",
            "com.transsion.notebook/com.transsion.notebook.NoteBookActivity"
        ),
        "phone" to listOf(
            "com.google.android.dialer/com.google.android.dialer.extensions.GoogleDialtactsActivity",
            "com.android.dialer/com.android.dialer.main.impl.MainActivity",
            "com.samsung.android.dialer/com.samsung.android.dialer.DialtactsActivity",
            "com.android.contacts/com.android.contacts.activities.TwelveKeyDialer",
            "com.android.phone/com.android.phone.DialtactsContactsEntryActivity"
        ),
        "playstore" to listOf(
            "com.android.vending/com.android.vending.AssetBrowserActivity"
        ),
        "playgames" to listOf(
            "com.google.android.play.games/com.google.android.gms.games.ui.destination.main.MainActivity"
        ),
        "recorder" to listOf(
            "com.google.android.apps.recorder/com.google.android.apps.recorder.MainActivity",
            "com.android.soundrecorder/com.android.soundrecorder.SoundRecorder"
        ),
        "settings" to listOf(
            "com.android.settings/com.android.settings.Settings"
        ),
        "telegram" to listOf(
            "org.telegram.messenger/org.telegram.messenger.DefaultIcon",
            "org.telegram.messenger.web/org.telegram.messenger.DefaultIcon"
        ),
        "twitter" to listOf(
            "com.twitter.android/com.twitter.android.StartActivity"
        ),
        "whatsapp" to listOf(
            "com.whatsapp/com.whatsapp.Main",
            "com.whatsapp/com.whatsapp.HomeActivity"
        ),
        "youtube" to listOf(
            "com.google.android.youtube/com.google.android.youtube.HomeActivity",
            "com.google.android.youtube/com.google.android.youtube.app.honeycomb.Shell\$HomeActivity"
        ),
        "ytmusic" to listOf(
            "com.google.android.apps.youtube.music/com.google.android.apps.youtube.music.activities.MusicActivity"
        ),
        "wechat" to listOf(
            "com.tencent.mm/com.tencent.mm.ui.LauncherUI"
        ),
        "gamespace" to listOf(
            "com.transsion.gamespace/com.transsion.gamespace.activity.GameSpaceActivity"
        ),
        "phonemanager" to listOf(
            "com.transsion.phonemanager/com.transsion.phonemanager.MainActivity"
        )
    )
}
