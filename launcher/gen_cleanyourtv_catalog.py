#!/usr/bin/env python3
"""Generate launcher/app/src/main/assets/cleanyourtv_profiles.tsv from examples/*/tv.json and debloat.txt.

Keeps the launcher's on-TV CleanYourTV cleanup catalog synchronized with all tested TV profiles in
examples/ while excluding core Android / TV middleware packages and assigning every package a
verified safety tier (S=safe, O=optional, C=caution) and category.
"""
import json
from pathlib import Path
import re
import sys

ROOT = Path(__file__).resolve().parent.parent
EXAMPLES = ROOT / "examples"
OUTPUT = Path(__file__).resolve().parent / "app" / "src" / "main" / "assets" / "cleanyourtv_profiles.tsv"

PACKAGE_RE = re.compile(r"^[A-Za-z_][A-Za-z0-9_]*(\.[A-Za-z0-9_]+)+$")
# Same core blocklist as tools/disable.sh and tools/recovery.py.
CORE_RE = re.compile(
    r"^(android|android\.ext\.(services|shared)|com\.android\.systemui|com\.android\.shell|"
    r"com\.android\.phone|com\.android\.settings|com\.android\.tv\.settings|"
    r"com\.(google\.)?android\.(permissioncontroller|packageinstaller|ext\.services|ext\.shared|modulemetadata)|"
    r"com\.google\.android\.overlay\.modules.*|com\.android\.providers\..*|"
    r"com\.cltv\.mal|com\.mediatek\.(tis|tv\.service|tv\.agent))$"
)
CORE_OK = re.compile(r"^com\.android\.providers\.(calendar|contacts|userdictionary|blockednumber)$")
ALWAYS_PROTECTED = {
    "com.google.android.gms",
    "com.android.vending",
    "com.gathin.tvhome",
}

EXACT_CLASSIFICATION = {
    "com.google.android.tungsten.setupwraith": ("C", "setupwraith"),
    "com.google.android.partnersetup": ("C", "partner_setup"),
    "com.tcl.dashboard": ("C", "vendor_service"),
    "com.tcl.interactive": ("C", "vendor_service"),
    "com.tcl.guard": ("C", "vendor_service"),
    "com.tcl.UpdatePeripheral": ("C", "updater"),
    "com.tcl.logkit": ("S", "telemetry"),
    "com.tcl.usercenter": ("O", "account_store"),
    "com.google.android.feedback": ("S", "feedback"),
    "com.android.tv.feedbackconsent": ("S", "feedback"),
    "com.android.adservices.api": ("S", "ads"),
    "com.android.ondevicepersonalization.services": ("S", "personalization"),
    "com.android.federatedcompute.services": ("S", "personalization"),
    "com.tcl.channelplus": ("O", "streaming"),
    "com.tcl.waterfall.overseas": ("O", "streaming"),
    "com.tcl.tv.tclhome_passive": ("S", "promos"),
    "com.tcl.partnercustomizer": ("S", "promos"),
    "com.tcl.messagebox": ("S", "promos"),
    "android.autoinstalls.config.google.gtvpai": ("S", "autoinstall"),
    "com.tcl.exhibit": ("S", "retail"),
    "com.tcl.esticker": ("S", "retail"),
    "com.tcl.hotelmenu": ("S", "hotel"),
    "com.tcl.ocean.instructions": ("O", "guides"),
    "com.tcl.repairguide": ("O", "guides"),
    "com.tcl.smartalexa": ("O", "voice"),
    "com.google.android.play.games": ("O", "games"),
    "com.google.android.youtube.tvmusic": ("O", "music"),
    "com.google.android.katniss": ("O", "voice"),
}


def clean_text(value: str) -> str:
    return re.sub(r"[\t\r\n]+", " ", value or "").strip()


def is_protected(pkg: str) -> bool:
    if not PACKAGE_RE.fullmatch(pkg):
        return True
    if pkg in ALWAYS_PROTECTED:
        return True
    return bool(CORE_RE.match(pkg) and not CORE_OK.match(pkg))


def pick_better_note(existing: str, candidate: str) -> str:
    if not candidate:
        return existing
    trimmed = candidate[:96].strip()
    if not existing:
        return trimmed
    if len(existing) < 12 and len(trimmed) >= 12:
        return trimmed
    if 12 <= len(trimmed) < len(existing):
        return trimmed
    return existing


def has(pattern: str, text: str) -> bool:
    return bool(re.search(pattern, text, re.IGNORECASE))


def classify_by_text(pkg_lower: str, text: str, allow_package_rules: bool) -> tuple[str, str] | None:
    # 1. CAUTION (C) — launchers, setupwraith, factory/engineering tools, firmware updaters, partner setup
    if allow_package_rules:
        if (
            has(
                r"(?:^|\.)(?:cvte\.tv\.launcher|launcherx|tvlauncher|leanbacklauncher|mitv\.tvhome|"
                r"customerlauncher|haiermatrix|sky2dlauncherv\d*|jmlauncher|htclauncher|oneplus\.tv\.launcher|"
                r"smart\.tv\.launcher|tcl\.tv\.launcher|tcl\.launcher|falcon\.launcher|ffalcon\.launcher|"
                r"amazon\.tv\.launcher)\b",
                pkg_lower,
            )
            and not has(r"customizer|recommendation|widget|website_launcher", pkg_lower)
        ):
            return ("C", "launcher")
        if has(r"\bpartnersetup\b|partner\.setup", pkg_lower):
            return ("C", "partner_setup")
        if has(r"\b(factory|autotest|engmode|engmenu|testmode|dragonatt|serialport)\b|\.fac\.|\bfac\.menu\b|\bcit\b", pkg_lower):
            return ("C", "factory")
        if has(r"(?:^|\.|_)(f?ota|updateperipheral|firmware|sysupdate|systemupdate|softwareupdate|updater|upgrade)\b", pkg_lower):
            return ("C", "updater")

    if has(r"\bstock launcher\b|\bdefault launcher\b|\bhome launcher\b", text) and not has(
        r"customizer|promo|recommendation", text
    ):
        return ("C", "launcher")
    if has(r"\bfactory\b|\bengineering menu\b|\bburn-in\b|\bproduction-line\b|\baging test\b", text):
        return ("C", "factory")
    if has(r"\bfirmware\b|\bota update\b|\bsystem update\b|\bsoftware update\b|\bsoundbar\b", text):
        return ("C", "updater")

    # 2. SAFE (S) — ACR, telemetry, feedback, personalization, autoinstall, retail, hotel, ads, promos, phone leftovers
    if (allow_package_rules and has(r"\b(samba|sambasdk|inscape|nielsen|acr)\b", pkg_lower)) or has(
        r"\bacr\b|\bsamba tv\b|\bcontent recognition\b", text
    ):
        return ("S", "acr")
    if (allow_package_rules and has(r"\b(autoinstalls?|gtvpai|partnerinstall|appinstall)\b", pkg_lower)) or has(
        r"\bauto-?install|\bsilently install|\bpartner app", text
    ):
        return ("S", "autoinstall")
    if (allow_package_rules and has(r"\b(feedback|feedbackconsent)\b", pkg_lower)) or has(r"\bfeedback\b", text):
        return ("S", "feedback")
    if (allow_package_rules and has(r"\b(ondevicepersonalization|federatedcompute|personalization)\b", pkg_lower)) or has(
        r"\bpersonalization\b", text
    ):
        return ("S", "personalization")
    if (
        allow_package_rules
        and has(
            r"\b(logkit|logmanager|crashmanager|crashreport|metrics|telemetry|analytics|bugreport|"
            r"diagnostics|diag|track|collector|deviceagent|qterics|usagestats|firebase|appmeasurement|"
            r"flurry|mixpanel|report)\b",
            pkg_lower,
        )
    ) or has(
        r"\btelemetry\b|\banalytics\b|\btracking\b|\blog capture\b|\blogging\b|\bdiagnostics?\b|"
        r"\bmetrics\b|\bcrash report|\busage report|\bphone-home\b|\bdata collection\b",
        text,
    ):
        return ("S", "telemetry")
    if (
        allow_package_rules
        and has(r"\b(exhibit|esticker|eshop|retail|demo|storemode|shopmode|showcase|sticker)\b", pkg_lower)
    ) or has(r"\bretail\b|\bstore demo\b|\bdemo mode\b|\bshop demo\b|\be-?sticker\b", text):
        return ("S", "retail")
    if (allow_package_rules and has(r"\b(hotel|hospitality|procentric|b2b)\b", pkg_lower)) or has(
        r"\bhotel\b|\bhospitality\b", text
    ):
        return ("S", "hotel")
    if (
        allow_package_rules
        and has(
            r"\b(simappdialog|pixelmigrate|carriersetup|cellbroadcast|telephony|mms|stk|telecom)\b",
            pkg_lower,
        )
    ) or has(r"\bphone\b.*\bleftover|\bsim toolkit\b|\bcarrier\b", text):
        return ("S", "phone_leftover")
    if (
        allow_package_rules
        and has(
            r"\b(adservices|advertising|admob|adservice|adagent|adplayer|adview|doubleclick|sponsored|adsdk)\b|(?:\.|_)ads(?:\.|_|$)",
            pkg_lower,
        )
    ) or has(r"\bprivacy sandbox\b|\badvertis|\bads\b|\bsplash ad\b|\bboot ad\b|\bbanner ad\b|\bad service", text):
        return ("S", "ads")
    if (
        allow_package_rules
        and has(
            r"\b(recommendations?|partnercustomizer|home_passive|messagebox|push|promo|spotlight|"
            r"discover|trending|marquee|carousel|launcherxcustomizer)\b",
            pkg_lower,
        )
    ) or has(
        r"\brecommendations?\b|\bpromos?\b|\bpromotions?\b|\bhome row|\bsponsored row|\bpush message|\bmarketing\b|\bnag",
        text,
    ):
        return ("S", "promos")

    # 3. OPTIONAL (O) — user-facing apps & features
    if (
        allow_package_rules
        and has(r"\b(katniss|alexa|bixby|voice|assistant|speech|tts|vui|aiagent|iflytek|googlequicksearchbox)\b", pkg_lower)
    ) or has(r"\bassistant\b|\balexa\b|\bvoice\b|\bmicrophone\b|\bspeech\b|\btext-to-speech\b", text):
        return ("O", "voice")
    if (
        allow_package_rules
        and has(
            r"\b(mediashell|chromecast|miracast|airplay|dlna|widi|screenmirror|magiconnect|tcast|fling|casting)\b|(?:\.|_)cast(?:\.|_|$)",
            pkg_lower,
        )
    ) or has(r"\bchromecast\b|\bairplay\b|\bmiracast\b|\bscreen mirror|\bcasting\b|\bcast\b", text):
        return ("O", "cast")
    if (
        allow_package_rules
        and has(r"\b(games?|gamestream|geforce|stadia|luna|xbox|arcade|gaming|gamebar|gamecenter)\b", pkg_lower)
    ) or has(r"\bgames?\b|\bgaming\b", text):
        return ("O", "games")
    if (
        allow_package_rules
        and has(
            r"\b(music|spotify|deezer|tidal|pandora|iheart|tunein|gaana|saavn|radio|karaoke|fmradio|tvmusic|karafun|audiolink)\b",
            pkg_lower,
        )
    ) or has(r"\bmusic\b|\bradio\b|\bkaraoke\b", text):
        return ("O", "music")
    if (
        allow_package_rules
        and has(r"\b(inputmethod|ime|keyboard|pinyin|zhuyin|korean|hindi|japanese)\b", pkg_lower)
    ) or has(r"\bkeyboard\b|\binput method\b", text):
        return ("O", "keyboard")
    if (
        allow_package_rules
        and has(r"\b(manual|emanual|instructions?|guide|help|support|faq|tutorial|tips|repairguide|eletronicpolicy|warranty)\b", pkg_lower)
    ) or has(r"\bmanual\b|\bguide\b|\bhelp\b|\binstructions?\b|\bsupport\b|\btutorial\b|\bwarranty\b", text):
        return ("O", "guides")
    if (
        allow_package_rules
        and has(
            r"\b(usercenter|account|passport|login|signin|member|vip|pay|billing|wallet|shop|store|market|"
            r"appstore|vstore|vstoresubclient|getapps|shopping)\b",
            pkg_lower,
        )
    ) or has(r"\baccount\b|\bsign-?in\b|\bapp store\b|\bstore\b|\bbilling\b|\bpayment\b|\bshopping\b|\bvip\b", text):
        return ("O", "account_store")
    if (
        allow_package_rules
        and has(
            r"\b(netflix|youtube|disney|hulu|prime|amazonvideo|avod|hbo|peacock|paramount|pluto|tubi|plex|"
            r"rakuten|viaplay|molotov|canal|bbc|itv|channel4|channel5|hotstar|zee5|sonyliv|voot|jiocinema|"
            r"iqiyi|youku|tencent|bilibili|mango|okko|ivi|kinopoisk|wink|kion|premier|megogo|vudu|fandango|"
            r"sling|crunchyroll|dazn|espn|fox|cbs|nbc|abc|cnn|bloomberg|news|iptv|livetv|channelplus|"
            r"waterfall|freevee|imdb|xumo|haystack|redbull|vimeo|twitch|tiktok|facebook|instagram|twitter|"
            r"vod|cinema|movie|video|stream|tvplus|fast|hbbtv|youview|freeview|braviacore|sonypictures|"
            r"appletv|atve|mubi|claro|catchplay|chocotv|shemaroo|zeus|pvr|recapp|recording)\b",
            pkg_lower,
        )
    ) or has(
        r"\bstreaming\b|\bmovies?\b|\bcinema\b|\bchannels?\b|\bvideo\b|\bnews\b|\bsports?\b|\bbroadcaster|"
        r"\bcatch-?up\b|\biptv\b|\bott\b|\bvod\b|\bpvr\b|\busb recording\b",
        text,
    ):
        return ("O", "streaming")
    if (
        allow_package_rules
        and has(
            r"\b(browser|chrome|silk|opera|firefox|puffin|weather|calendar|contacts|gallery|photo|"
            r"screensaver|backdrop|dreamx?|clock|calculator|filemanager|mediacenter|mediaplayer|camera|"
            r"meet|duo|zoom|companion|iot|smarthome|homekit|wellness|fitness|kids|education|social|print|"
            r"spooler|bookmark|email|mail|documentsui|downloads|vpn|speedtest|estrongs|bluetoothspeaker|calibration)\b",
            pkg_lower,
        )
    ) or has(
        r"\bbrowser\b|\bweather\b|\bcalendar\b|\bcontacts\b|\bgallery\b|\bscreensaver\b|\bbackdrop\b|"
        r"\bambient\b|\bmedia player\b|\bsmart home\b|\biot\b|\bkids\b|\bprint\b|\bemail\b|\bfitness\b|"
        r"\bcamera\b|\bcompanion\b|\butility\b|\bbluetooth speaker\b",
        text,
    ):
        return ("O", "utility_app")

    return None


def classify_package(pkg: str, notes: list[str], sections: list[str]) -> tuple[str, str]:
    if pkg in EXACT_CLASSIFICATION:
        return EXACT_CLASSIFICATION[pkg]

    pkg_lower = pkg.lower()
    note_txt = " ".join(notes[:3])
    sec_txt = " ".join(sections[:3])

    # Pass 1: high-precision match on package name + inline comments only.
    direct = classify_by_text(pkg_lower, note_txt, allow_package_rules=True)
    if direct is not None:
        return direct

    # Pass 2: fallback to section headers above the package in debloat.txt.
    from_section = classify_by_text(pkg_lower, sec_txt, allow_package_rules=False)
    if from_section is not None:
        return from_section

    combined = note_txt + " " + sec_txt
    if has(r"\bpreloaded?\b|\bbloat\b|\boptional\b|\bby choice\b|\bowner.s choice\b|\bnot used\b|\bunwanted\b|\bthird-party\b|\b3rd-party\b|\bapps?\b", combined):
        return ("O", "bloat_app")

    return ("C", "vendor_service")


def main() -> int:
    if not EXAMPLES.is_dir():
        print(f"examples directory not found: {EXAMPLES}", file=sys.stderr)
        return 1

    pkg_notes: dict[str, list[str]] = {}
    pkg_best_note: dict[str, str] = {}
    pkg_sections: dict[str, list[str]] = {}
    all_pkgs: set[str] = set()
    profiles = []

    for tv_json in sorted(EXAMPLES.glob("*/tv.json")):
        folder = tv_json.parent
        debloat = folder / "debloat.txt"
        if not debloat.is_file():
            continue
        meta = json.loads(tv_json.read_text(encoding="utf-8"))
        brand = clean_text(meta.get("brand", ""))
        tv_name = clean_text(meta.get("tv", "")) or folder.name
        os_name = clean_text(meta.get("os", ""))

        plist = []
        seen = set()
        section = ""
        for raw_line in debloat.read_text(encoding="utf-8-sig", errors="replace").splitlines():
            stripped = raw_line.strip()
            if not stripped:
                section = ""
                continue
            if stripped.startswith("#"):
                hdr = clean_text(stripped.lstrip("#"))
                if hdr and not hdr.startswith(("Apply:", "Undo:", "http", "com.", "android.")):
                    section = hdr[:100]
                continue
            parts = raw_line.split("#", 1)
            code = parts[0].strip()
            if not code:
                continue
            pkg = code.split()[0]
            if is_protected(pkg) or pkg in seen:
                continue
            seen.add(pkg)
            plist.append(pkg)
            all_pkgs.add(pkg)
            note = clean_text(parts[1]) if len(parts) > 1 else ""
            if note:
                pkg_best_note[pkg] = pick_better_note(pkg_best_note.get(pkg, ""), note)
                nlist = pkg_notes.setdefault(pkg, [])
                if note not in nlist:
                    nlist.append(note)
            if section:
                slist = pkg_sections.setdefault(pkg, [])
                if section not in slist:
                    slist.append(section)

        if plist:
            profiles.append((clean_text(folder.name), brand, tv_name, os_name, plist))

    pkg_list = sorted(all_pkgs)
    pkg_idx = {pkg: idx for idx, pkg in enumerate(pkg_list)}

    tier_counts = {"S": 0, "O": 0, "C": 0}
    lines = ["V2"]
    for pkg in pkg_list:
        risk, category = classify_package(pkg, pkg_notes.get(pkg, []), pkg_sections.get(pkg, []))
        tier_counts[risk] += 1
        lines.append(f"P\t{pkg}\t{risk}\t{category}\t{pkg_best_note.get(pkg, '')}")
    for profile_id, brand, tv_name, os_name, plist in profiles:
        indices = ",".join(str(pkg_idx[pkg]) for pkg in plist)
        lines.append(f"T\t{profile_id}\t{brand}\t{tv_name}\t{os_name}\t{indices}")

    OUTPUT.parent.mkdir(parents=True, exist_ok=True)
    OUTPUT.write_text("\n".join(lines) + "\n", encoding="utf-8", newline="\n")
    print(
        f"Wrote {OUTPUT}: {len(profiles)} profiles, {len(pkg_list)} unique packages "
        f"(S={tier_counts['S']}, O={tier_counts['O']}, C={tier_counts['C']}), "
        f"{OUTPUT.stat().st_size} bytes"
    )
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
