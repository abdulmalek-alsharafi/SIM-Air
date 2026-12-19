package com.simair.app.data;

import com.simair.app.i18n.L;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Structured country/region and carrier catalog: flags, Arabic and English
 * names, ISO codes, popular groupings, and real carrier MCC+MNC values.
 * English is the base language; Arabic names are shown when Arabic is active.
 */
public final class RegionCatalog {

    public static final class RegionItem {
        public final String code;        // 2-letter uppercase ISO, e.g. "JP"
        public final String arName;      // Arabic name, e.g. "اليابان"
        public final String enName;      // English name, e.g. "Japan"
        public final String flag;        // flag emoji for the region
        public final String group;       // English group name (stable key), e.g. "Asia"
        public final String groupAr;     // Arabic group name, e.g. "آسيا"
        public final boolean popular;    // shown as a quick-pick popular chip

        public RegionItem(String code, String arName, String enName, String flag,
                          String group, String groupAr, boolean popular) {
            this.code = code;
            this.arName = arName;
            this.enName = enName;
            this.flag = flag;
            this.group = group;
            this.groupAr = groupAr;
            this.popular = popular;
        }

        /** Region name in the active language (Arabic or English base). */
        public String displayName() {
            return L.isArabic() ? arName : enName;
        }

        public String displayTitle() {
            return flag + "  " + displayName();
        }

        /** Group header in the active language (Arabic or English base). */
        public String groupTitle() {
            return L.t(group, groupAr);
        }

        public boolean matches(String queryLower) {
            if (queryLower == null || queryLower.isEmpty()) return true;
            return code.toLowerCase(Locale.ROOT).contains(queryLower)
                    || arName.toLowerCase(Locale.ROOT).contains(queryLower)
                    || enName.toLowerCase(Locale.ROOT).contains(queryLower)
                    || group.toLowerCase(Locale.ROOT).contains(queryLower)
                    || groupAr.toLowerCase(Locale.ROOT).contains(queryLower);
        }
    }

    public static final class CarrierItem {
        public final String regionCode;  // "JP"
        public final String label;       // display label (Latin brand name), e.g. "NTT docomo"
        public final String spn;         // full carrier name written to the system, e.g. "NTT docomo"
        public final String shortName;   // short PNN name written to the system, e.g. "docomo"
        public final String mccMnc;      // standard MCC+MNC, e.g. "44010"

        public CarrierItem(String regionCode, String label, String spn, String shortName, String mccMnc) {
            this.regionCode = regionCode;
            this.label = label;
            this.spn = spn;
            this.shortName = shortName;
            this.mccMnc = mccMnc;
        }

        public boolean matches(String queryLower) {
            if (queryLower == null || queryLower.isEmpty()) return true;
            return label.toLowerCase(Locale.ROOT).contains(queryLower)
                    || spn.toLowerCase(Locale.ROOT).contains(queryLower)
                    || shortName.toLowerCase(Locale.ROOT).contains(queryLower)
                    || mccMnc.contains(queryLower)
                    || regionCode.toLowerCase(Locale.ROOT).contains(queryLower);
        }
    }

    private static final List<RegionItem> REGIONS = Collections.unmodifiableList(Arrays.asList(
            // Popular first
            new RegionItem("JP", "اليابان", "Japan", "\uD83C\uDDEF\uD83C\uDDF5", "Asia", "آسيا", true),
            new RegionItem("US", "الولايات المتحدة", "United States", "\uD83C\uDDFA\uD83C\uDDF8", "Americas", "الأمريكتان", true),
            new RegionItem("GB", "المملكة المتحدة", "United Kingdom", "\uD83C\uDDEC\uD83C\uDDE7", "Europe", "أوروبا", true),
            new RegionItem("TW", "تايوان", "Taiwan", "\uD83C\uDDF9\uD83C\uDDFC", "Asia", "آسيا", true),
            new RegionItem("SG", "سنغافورة", "Singapore", "\uD83C\uDDF8\uD83C\uDDEC", "Asia", "آسيا", true),
            new RegionItem("KR", "كوريا الجنوبية", "South Korea", "\uD83C\uDDF0\uD83C\uDDF7", "Asia", "آسيا", true),
            new RegionItem("HK", "هونغ كونغ", "Hong Kong", "\uD83C\uDDED\uD83C\uDDF0", "Asia", "آسيا", true),
            // Rest of Asia
            new RegionItem("MY", "ماليزيا", "Malaysia", "\uD83C\uDDF2\uD83C\uDDFE", "Asia", "آسيا", false),
            new RegionItem("TH", "تايلاند", "Thailand", "\uD83C\uDDF9\uD83C\uDDED", "Asia", "آسيا", false),
            new RegionItem("VN", "فيتنام", "Vietnam", "\uD83C\uDDFB\uD83C\uDDF3", "Asia", "آسيا", false),
            new RegionItem("ID", "إندونيسيا", "Indonesia", "\uD83C\uDDEE\uD83C\uDDE9", "Asia", "آسيا", false),
            new RegionItem("PH", "الفلبين", "Philippines", "\uD83C\uDDF5\uD83C\uDDED", "Asia", "آسيا", false),
            new RegionItem("MO", "ماكاو", "Macau", "\uD83C\uDDF2\uD83C\uDDF4", "Asia", "آسيا", false),
            new RegionItem("AE", "الإمارات العربية المتحدة", "UAE", "\uD83C\uDDE6\uD83C\uDDEA", "Middle East & Asia", "الشرق الأوسط وآسيا", false),
            new RegionItem("IN", "الهند", "India", "\uD83C\uDDEE\uD83C\uDDF3", "Asia", "آسيا", false),
            new RegionItem("TR", "تركيا", "Turkey", "\uD83C\uDDF9\uD83C\uDDF7", "Middle East & Europe", "الشرق الأوسط وأوروبا", false),
            // Europe
            new RegionItem("DE", "ألمانيا", "Germany", "\uD83C\uDDE9\uD83C\uDDEA", "Europe", "أوروبا", false),
            new RegionItem("FR", "فرنسا", "France", "\uD83C\uDDEB\uD83C\uDDF7", "Europe", "أوروبا", false),
            new RegionItem("NL", "هولندا", "Netherlands", "\uD83C\uDDF3\uD83C\uDDF1", "Europe", "أوروبا", false),
            new RegionItem("IT", "إيطاليا", "Italy", "\uD83C\uDDEE\uD83C\uDDF9", "Europe", "أوروبا", false),
            new RegionItem("ES", "إسبانيا", "Spain", "\uD83C\uDDEA\uD83C\uDDF8", "Europe", "أوروبا", false),
            new RegionItem("CH", "سويسرا", "Switzerland", "\uD83C\uDDE8\uD83C\uDDED", "Europe", "أوروبا", false),
            new RegionItem("SE", "السويد", "Sweden", "\uD83C\uDDF8\uD83C\uDDEA", "Europe", "أوروبا", false),
            new RegionItem("PL", "بولندا", "Poland", "\uD83C\uDDF5\uD83C\uDDF1", "Europe", "أوروبا", false),
            new RegionItem("PT", "البرتغال", "Portugal", "\uD83C\uDDF5\uD83C\uDDF9", "Europe", "أوروبا", false),
            new RegionItem("IE", "أيرلندا", "Ireland", "\uD83C\uDDEE\uD83C\uDDEA", "Europe", "أوروبا", false),
            new RegionItem("RU", "روسيا", "Russia", "\uD83C\uDDF7\uD83C\uDDFA", "Europe", "أوروبا", false),
            // Americas, Oceania, Africa, China
            new RegionItem("CA", "كندا", "Canada", "\uD83C\uDDE8\uD83C\uDDE6", "Americas", "الأمريكتان", false),
            new RegionItem("AU", "أستراليا", "Australia", "\uD83C\uDDE6\uD83C\uDDFA", "Oceania", "أوقيانوسيا", false),
            new RegionItem("NZ", "نيوزيلندا", "New Zealand", "\uD83C\uDDF3\uD83C\uDDFF", "Oceania", "أوقيانوسيا", false),
            new RegionItem("BR", "البرازيل", "Brazil", "\uD83C\uDDE7\uD83C\uDDF7", "Americas", "الأمريكتان", false),
            new RegionItem("MX", "المكسيك", "Mexico", "\uD83C\uDDF2\uD83C\uDDFD", "Americas", "الأمريكتان", false),
            new RegionItem("AR", "الأرجنتين", "Argentina", "\uD83C\uDDE6\uD83C\uDDF7", "Americas", "الأمريكتان", false),
            new RegionItem("ZA", "جنوب أفريقيا", "South Africa", "\uD83C\uDDFF\uD83C\uDDE6", "Africa", "أفريقيا", false),
            new RegionItem("CN", "الصين (البر الرئيسي)", "China", "\uD83C\uDDE8\uD83C\uDDF3", "Asia", "آسيا", false)
    ));

    private static final List<CarrierItem> CARRIERS = Collections.unmodifiableList(Arrays.asList(
            // JP
            new CarrierItem("JP", "NTT docomo", "NTT docomo", "docomo", "44010"),
            new CarrierItem("JP", "au by KDDI", "au", "au", "44051"),
            new CarrierItem("JP", "SoftBank", "SoftBank", "SoftBank", "44020"),
            new CarrierItem("JP", "Rakuten Mobile", "Rakuten", "Rakuten", "44011"),
            // US
            new CarrierItem("US", "T-Mobile USA", "T-Mobile", "T-Mobile", "310260"),
            new CarrierItem("US", "AT&T Mobility", "AT&T", "AT&T", "310410"),
            new CarrierItem("US", "Verizon Wireless", "Verizon", "Verizon", "311480"),
            new CarrierItem("US", "Mint Mobile", "Mint", "Mint", "310240"),
            // GB
            new CarrierItem("GB", "EE UK", "EE", "EE", "23430"),
            new CarrierItem("GB", "Vodafone UK", "Vodafone UK", "Vodafone", "23415"),
            new CarrierItem("GB", "O2 UK", "O2 - UK", "O2", "23410"),
            new CarrierItem("GB", "Three UK", "3 UK", "3", "23420"),
            // TW
            new CarrierItem("TW", "Chunghwa Telecom", "Chunghwa Telecom", "CHT", "46692"),
            new CarrierItem("TW", "Taiwan Mobile", "Taiwan Mobile", "TWM", "46697"),
            new CarrierItem("TW", "FarEasTone", "FarEasTone", "FET", "46601"),
            // SG
            new CarrierItem("SG", "Singtel", "Singtel", "Singtel", "52501"),
            new CarrierItem("SG", "StarHub", "StarHub", "StarHub", "52505"),
            new CarrierItem("SG", "M1", "M1", "M1", "52503"),
            // KR
            new CarrierItem("KR", "SK Telecom", "SKTelecom", "SKT", "45005"),
            new CarrierItem("KR", "KT Corporation", "KT", "KT", "45008"),
            new CarrierItem("KR", "LG U+", "LG U+", "U+", "45006"),
            // HK
            new CarrierItem("HK", "CSL / HKT", "csl.", "csl", "45400"),
            new CarrierItem("HK", "SmarTone", "SmarTone", "SmarTone", "45406"),
            new CarrierItem("HK", "3 Hong Kong", "3HK", "3HK", "45403"),
            new CarrierItem("HK", "CMHK", "CMHK", "CMHK", "45412"),
            // MY
            new CarrierItem("MY", "Maxis", "Maxis", "Maxis", "50212"),
            new CarrierItem("MY", "CelcomDigi", "CelcomDigi", "Celcom", "50219"),
            new CarrierItem("MY", "U Mobile", "U Mobile", "UMobile", "50218"),
            // TH
            new CarrierItem("TH", "AIS Thailand", "AIS", "AIS", "52003"),
            new CarrierItem("TH", "TrueMove H", "TRUE-H", "TRUE-H", "52004"),
            new CarrierItem("TH", "DTAC", "dtac", "dtac", "52005"),
            // VN
            new CarrierItem("VN", "Viettel Mobile", "Viettel", "Viettel", "45204"),
            new CarrierItem("VN", "Vinaphone", "VINAPHONE", "Vina", "45202"),
            new CarrierItem("VN", "MobiFone", "MobiFone", "MobiFone", "45201"),
            // ID
            new CarrierItem("ID", "Telkomsel", "Telkomsel", "TSEL", "51010"),
            new CarrierItem("ID", "Indosat Ooredoo", "Indosat", "IM3", "51001"),
            new CarrierItem("ID", "XL Axiata", "XL", "XL", "51011"),
            // PH
            new CarrierItem("PH", "Globe Telecom", "Globe", "Globe", "51502"),
            new CarrierItem("PH", "Smart Communications", "SMART", "SMART", "51503"),
            new CarrierItem("PH", "DITO Telecommunity", "DITO", "DITO", "51566"),
            // MO
            new CarrierItem("MO", "CTM", "CTM", "CTM", "45501"),
            new CarrierItem("MO", "3 Macau", "3 Macau", "3MO", "45503"),
            // AE
            new CarrierItem("AE", "Etisalat (e&)", "e&", "e&", "42402"),
            new CarrierItem("AE", "du", "du", "du", "42403"),
            // IN
            new CarrierItem("IN", "Reliance Jio", "Jio 4G", "Jio", "405854"),
            new CarrierItem("IN", "Bharti Airtel", "airtel", "airtel", "40410"),
            new CarrierItem("IN", "Vodafone Idea (Vi)", "Vi India", "Vi", "40420"),
            // TR
            new CarrierItem("TR", "Turkcell", "TURKCELL", "Turkcell", "28601"),
            new CarrierItem("TR", "Vodafone TR", "Vodafone TR", "Vodafone", "28602"),
            // DE
            new CarrierItem("DE", "Telekom DE", "Telekom.de", "Telekom", "26201"),
            new CarrierItem("DE", "Vodafone DE", "Vodafone.de", "Vodafone", "26202"),
            new CarrierItem("DE", "O2 DE", "o2 - de", "o2-de", "26203"),
            // FR
            new CarrierItem("FR", "Orange FR", "Orange F", "Orange", "20801"),
            new CarrierItem("FR", "SFR", "F SFR", "SFR", "20810"),
            new CarrierItem("FR", "Free Mobile", "Free", "Free", "20815"),
            new CarrierItem("FR", "Bouygues Telecom", "Bouygues", "BYTEL", "20820"),
            // NL
            new CarrierItem("NL", "KPN NL", "KPN", "KPN", "20408"),
            new CarrierItem("NL", "Odido (T-Mobile NL)", "Odido", "Odido", "20416"),
            new CarrierItem("NL", "Vodafone NL", "vodafone NL", "Vodafone", "20404"),
            // IT
            new CarrierItem("IT", "TIM Italia", "TIM", "TIM", "22201"),
            new CarrierItem("IT", "Vodafone IT", "vodafone IT", "Vodafone", "22210"),
            new CarrierItem("IT", "WINDTRE", "WINDTRE", "WINDTRE", "22288"),
            // ES
            new CarrierItem("ES", "Movistar ES", "Movistar", "Movistar", "21407"),
            new CarrierItem("ES", "Vodafone ES", "vodafone ES", "Vodafone", "21401"),
            new CarrierItem("ES", "Orange ES", "Orange", "Orange", "21403"),
            // CH
            new CarrierItem("CH", "Swisscom", "Swisscom", "Swisscom", "22801"),
            new CarrierItem("CH", "Sunrise", "Sunrise", "Sunrise", "22802"),
            // SE
            new CarrierItem("SE", "Telia SE", "Telia", "Telia", "24001"),
            new CarrierItem("SE", "Tele2 SE", "Tele2", "Tele2", "24007"),
            // PL
            new CarrierItem("PL", "Orange PL", "Orange", "Orange", "26003"),
            new CarrierItem("PL", "T-Mobile PL", "T-Mobile.pl", "T-Mobile", "26002"),
            // PT
            new CarrierItem("PT", "MEO", "MEO", "MEO", "26806"),
            new CarrierItem("PT", "Vodafone PT", "vodafone P", "Vodafone", "26801"),
            // IE
            new CarrierItem("IE", "Vodafone IE", "vodafone IE", "Vodafone", "27201"),
            new CarrierItem("IE", "Three IE", "3", "3", "27205"),
            // RU
            new CarrierItem("RU", "MTS", "MTS RUS", "MTS", "25001"),
            new CarrierItem("RU", "MegaFon", "MegaFon", "MegaFon", "25002"),
            new CarrierItem("RU", "Beeline", "Beeline", "Beeline", "25099"),
            // CA
            new CarrierItem("CA", "Rogers Wireless", "Rogers", "Rogers", "302720"),
            new CarrierItem("CA", "Bell Mobility", "Bell", "Bell", "302610"),
            new CarrierItem("CA", "Telus Mobility", "TELUS", "TELUS", "302220"),
            // AU
            new CarrierItem("AU", "Telstra", "Telstra", "Telstra", "50501"),
            new CarrierItem("AU", "Optus", "Optus", "Optus", "50502"),
            new CarrierItem("AU", "Vodafone AU", "vodafone AU", "Vodafone", "50503"),
            // NZ
            new CarrierItem("NZ", "Spark NZ", "Spark NZ", "Spark", "53005"),
            new CarrierItem("NZ", "One NZ", "One NZ", "One NZ", "53001"),
            // BR
            new CarrierItem("BR", "Vivo Brasil", "VIVO", "VIVO", "72406"),
            new CarrierItem("BR", "Claro Brasil", "Claro BR", "Claro", "72405"),
            new CarrierItem("BR", "TIM Brasil", "TIM", "TIM", "72402"),
            // MX
            new CarrierItem("MX", "Telcel", "TELCEL", "Telcel", "334020"),
            new CarrierItem("MX", "AT&T Mexico", "AT&T", "AT&T", "334050"),
            // AR
            new CarrierItem("AR", "Personal AR", "Personal", "Personal", "72234"),
            new CarrierItem("AR", "Movistar AR", "Movistar", "Movistar", "72207"),
            // ZA
            new CarrierItem("ZA", "Vodacom", "Vodacom", "Vodacom", "65501"),
            new CarrierItem("ZA", "MTN ZA", "MTN-SA", "MTN", "65510"),
            // CN
            new CarrierItem("CN", "China Mobile", "China Mobile", "CMCC", "46000"),
            new CarrierItem("CN", "China Unicom", "China Unicom", "CUCC", "46001"),
            new CarrierItem("CN", "China Telecom", "China Telecom", "CTCC", "46011")
    ));

    private static final Map<String, RegionItem> REGION_BY_CODE = new LinkedHashMap<>();
    private static final Map<String, List<CarrierItem>> CARRIERS_BY_REGION = new LinkedHashMap<>();

    static {
        for (RegionItem r : REGIONS) {
            REGION_BY_CODE.put(r.code, r);
        }
        for (CarrierItem c : CARRIERS) {
            List<CarrierItem> list = CARRIERS_BY_REGION.get(c.regionCode);
            if (list == null) {
                list = new ArrayList<>();
                CARRIERS_BY_REGION.put(c.regionCode, list);
            }
            list.add(c);
        }
    }

    private RegionCatalog() {}

    public static List<RegionItem> getAllRegions() {
        return REGIONS;
    }

    public static List<RegionItem> getPopularRegions() {
        List<RegionItem> out = new ArrayList<>();
        for (RegionItem r : REGIONS) {
            if (r.popular) out.add(r);
        }
        return out;
    }

    public static RegionItem findRegion(String code) {
        if (code == null) return null;
        return REGION_BY_CODE.get(code.trim().toUpperCase(Locale.ROOT));
    }

    public static List<CarrierItem> getCarriersForRegion(String regionCode) {
        if (regionCode == null) return Collections.emptyList();
        List<CarrierItem> list = CARRIERS_BY_REGION.get(regionCode.trim().toUpperCase(Locale.ROOT));
        return list == null ? Collections.emptyList() : list;
    }

    public static List<CarrierItem> getAllCarriers() {
        return CARRIERS;
    }

    public static CarrierItem getDefaultCarrierForRegion(String regionCode) {
        List<CarrierItem> list = getCarriersForRegion(regionCode);
        return list.isEmpty() ? null : list.get(0);
    }

    public static String flagForCode(String iso) {
        RegionItem r = findRegion(iso);
        if (r != null) return r.flag;
        if (iso != null && iso.length() == 2) {
            String u = iso.toUpperCase(Locale.ROOT);
            char c1 = u.charAt(0);
            char c2 = u.charAt(1);
            if (c1 >= 'A' && c1 <= 'Z' && c2 >= 'A' && c2 <= 'Z') {
                int cp1 = 0x1F1E6 + (c1 - 'A');
                int cp2 = 0x1F1E6 + (c2 - 'A');
                return new String(Character.toChars(cp1)) + new String(Character.toChars(cp2));
            }
        }
        return "\uD83C\uDF10";
    }
}
