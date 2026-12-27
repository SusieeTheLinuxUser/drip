package io.github.susieethelinuxuser.drip.core

import java.net.URI
import java.net.URISyntaxException

enum class LinkType { DIRECT, NEEDS_STEPS }

data class CancelPage(val url: String?, val type: LinkType, val steps: CancelSteps)

/** Only documented paths have specific instructions. Use UNVERIFIED when no instructions could be confirmed. */
enum class CancelSteps(val helpUrl: String?) {
    UNVERIFIED(null),
    ADOBE("https://helpx.adobe.com/account/individual/subscriptions-and-plans/renewals-and-cancellations/cancel-adobe-subscription.html"),
    AMAZONPRIME("https://digprjsurvey.amazon.co.uk/csad/help/node/GTJQ7QZY7QL2HK4Y"),
    APPLE("https://support.apple.com/en-us/118428"),
    BITWARDEN("https://bitwarden.com/help/cancel-a-subscription/"),
    BOOKBEAT("https://support.bookbeat.com/hc/pl/articles/205662511-Jak-mog%C4%99-zako%C5%84czy%C4%87-swoj%C4%85-subskrypcj%C4%99"),
    CALM("https://support.calm.com/hc/en-us/articles/115002473607-How-to-Cancel-Your-Subscription-or-Free-Trial"),
    CHATGPT("https://help.openai.com/en/articles/7232927-canceling-your-chatgpt-subscription"),
    CLAUDE("https://support.claude.com/en/articles/8325617-cancel-your-pro-max-or-ultra-subscription"),
    CURSOR("https://prod.cursor.com/help/account-and-billing/pricing"),
    DISCORD("https://support.discord.com/hc/en-us/articles/19580873036695-How-to-Cancel-your-Nitro-Subscription"),
    DISNEYPLUS("https://help.disneyplus.com/article/disneyplus-cancel"),
    DROPBOX("https://help.dropbox.com/plans/downgrade-dropbox-individual-plans"),
    EA("https://help.ea.com/en/articles/ea-account/how-to-cancel-ea-play/"),
    EVERNOTE("https://help.evernote.com/hc/en-us/articles/115005949208-How-to-cancel-your-Evernote-subscription"),
    FIGMA("https://help.figma.com/hc/en-us/articles/360046216313-Upgrade-or-downgrade-your-plan"),
    GARMIN("https://support.garmin.com/en-US/?faq=6c11hgZZ2I3ynVwjJ9JQD9"),
    GITHUB("https://docs.github.com/en/billing/how-tos/manage-plan-and-licenses/downgrade-plan"),
    GITHUBCOPILOT("https://docs.github.com/en/copilot/how-tos/manage-your-account/view-and-change-your-copilot-plan"),
    GOOGLEGEMINI("https://support.google.com/accounts/answer/16476811"),
    GOOGLEONE("https://support.google.com/googleone/answer/9056360"),
    GOOGLEPLAY("https://support.google.com/googleplay/answer/7018481"),
    GRAMMARLY("https://support.grammarly.com/hc/en-us/articles/115000090172-How-to-cancel-your-subscription"),
    HBOMAX("https://help.hbomax.com/US/Answer/Detail/000002528"),
    ICLOUD("https://support.apple.com/en-gb/108318"),
    MEDIUM("https://help.medium.com/hc/en-us/articles/360033418214-Cancel-your-subscription"),
    MICROSOFT365("https://support.microsoft.com/en-us/accounts-billing/subscriptions/cancel-a-microsoft-365-subscription"),
    MIDJOURNEY("https://docs.midjourney.com/hc/en-us/articles/25384024738573-Canceling-Your-Subscription"),
    NETFLIX("https://help.netflix.com/en/node/407"),
    NORDVPN("https://support.nordvpn.com/hc/en-us/articles/19556844985489-How-to-cancel-auto-renewal-for-your-NordVPN-subscription"),
    NOTION("https://www.notion.com/help/upgrade-or-downgrade-your-plan"),
    ONE_PASSWORD("https://support.1password.com/manage-subscription/"),
    PATREON("https://support.patreon.com/hc/en-us/articles/360005502572-Canceling-a-paid-membership"),
    PLAYSTATION("https://www.playstation.com/pl-pl/support/store/cancel-ps-store-subscription/"),
    PRIMEVIDEO("https://www.primevideo.com/help?nodeId=GWGDSNXVPJ93UW5V"),
    PROTON("https://proton.me/support/manage-subscription"),
    SPOTIFY("https://support.spotify.com/us/article/cancel-premium/"),
    STRAVA("https://support.strava.com/en-us/articles/15401936-how-do-i-cancel-my-subscription"),
    SUBSTACK("https://support.substack.com/hc/en-us/articles/360037489252-How-do-I-cancel-my-paid-subscription-on-Substack"),
    SURFSHARK("https://support.surfshark.com/hc/en-us/articles/17673853278226-Manage-your-subscription"),
    TELEGRAM("https://telegram.org/faq_premium"),
    TIDAL("https://support.tidal.com/hc/en-us/articles/201314601-Cancel-Tidal-Subscription-or-Trial"),
    TINDER("https://www.help.tinder.com/hc/en-us/articles/115003554466-Cancel-your-subscription"),
    TODOIST("https://www.todoist.com/help/account-and-billing/billing/cancel-a-todoist-subscription-08AmJLVkC"),
    TWITCH("https://help.twitch.tv/s/article/cancelling-subscriptions"),
    UBER("https://help.uber.com/riders/article/canceling-my-uber-one-membership?nodeId=d44daf3d-4c96-44fd-9cb4-09252db29e8c"),
    YOUTUBE("https://support.google.com/youtube/answer/6308278"),
}

fun isWebLink(value: String): Boolean = try {
    val uri = URI(value)
    (uri.scheme.equals("https", true) || uri.scheme.equals("http", true)) &&
        !uri.host.isNullOrBlank() && uri.rawUserInfo == null && uri.port in -1..65535
} catch (_: URISyntaxException) {
    false
}
