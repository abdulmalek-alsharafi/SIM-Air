package com.github.nrfr.pro.data;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 国家/地区与运营商结构化目录：包含国旗、中英文名、ISO 码、热门分组、以及运营商真实 MCC+MNC。
 */
public final class RegionCatalog {

    public static final class RegionItem {
        public final String code;        // 2-letter uppercase ISO, e.g. "JP"
        public final String zhName;      // e.g. "日本"
        public final String enName;      // e.g. "Japan"
        public final String flag;        // e.g. "🇯🇵"
        public final String group;       // e.g. "亚洲热门", "欧美地区", ...
        public final boolean popular;    // 快捷热门胶囊展示

        public RegionItem(String code, String zhName, String enName, String flag, String group, boolean popular) {
            this.code = code;
            this.zhName = zhName;
            this.enName = enName;
            this.flag = flag;
            this.group = group;
            this.popular = popular;
        }

        public String displayTitle() {
            return flag + "  " + zhName;
        }

        public boolean matches(String queryLower) {
            if (queryLower == null || queryLower.isEmpty()) return true;
            return code.toLowerCase(Locale.ROOT).contains(queryLower)
                    || zhName.toLowerCase(Locale.ROOT).contains(queryLower)
                    || enName.toLowerCase(Locale.ROOT).contains(queryLower)
                    || group.toLowerCase(Locale.ROOT).contains(queryLower);
        }
    }

    public static final class CarrierItem {
        public final String regionCode;  // "JP"
        public final String label;       // 中文/展示名，如 "NTT docomo"
        public final String spn;         // 写入系统的运营商完整名，如 "NTT docomo"
        public final String shortName;   // 写入 PNN 短名，如 "docomo"
        public final String mccMnc;      // 标准 MCC+MNC，如 "44010"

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
            // 热门优先
            new RegionItem("JP", "日本", "Japan", "\uD83C\uDDEF\uD83C\uDDF5", "亚洲", true),
            new RegionItem("US", "美国", "United States", "\uD83C\uDDFA\uD83C\uDDF8", "美洲", true),
            new RegionItem("GB", "英国", "United Kingdom", "\uD83C\uDDEC\uD83C\uDDE7", "欧洲", true),
            new RegionItem("TW", "中国台湾", "Taiwan", "\uD83C\uDDF9\uD83C\uDDFC", "亚洲", true),
            new RegionItem("SG", "新加坡", "Singapore", "\uD83C\uDDF8\uD83C\uDDEC", "亚洲", true),
            new RegionItem("KR", "韩国", "South Korea", "\uD83C\uDDF0\uD83C\uDDF7", "亚洲", true),
            new RegionItem("HK", "中国香港", "Hong Kong", "\uD83C\uDDED\uD83C\uDDF0", "亚洲", true),
            // 亚洲其他
            new RegionItem("MY", "马来西亚", "Malaysia", "\uD83C\uDDF2\uD83C\uDDFE", "亚洲", false),
            new RegionItem("TH", "泰国", "Thailand", "\uD83C\uDDF9\uD83C\uDDED", "亚洲", false),
            new RegionItem("VN", "越南", "Vietnam", "\uD83C\uDDFB\uD83C\uDDF3", "亚洲", false),
            new RegionItem("ID", "印度尼西亚", "Indonesia", "\uD83C\uDDEE\uD83C\uDDE9", "亚洲", false),
            new RegionItem("PH", "菲律宾", "Philippines", "\uD83C\uDDF5\uD83C\uDDED", "亚洲", false),
            new RegionItem("MO", "中国澳门", "Macau", "\uD83C\uDDF2\uD83C\uDDF4", "亚洲", false),
            new RegionItem("AE", "阿联酋", "UAE", "\uD83C\uDDE6\uD83C\uDDEA", "中东与亚洲", false),
            new RegionItem("IN", "印度", "India", "\uD83C\uDDEE\uD83C\uDDF3", "亚洲", false),
            new RegionItem("TR", "土耳其", "Turkey", "\uD83C\uDDF9\uD83C\uDDF7", "中东与欧洲", false),
            // 欧洲
            new RegionItem("DE", "德国", "Germany", "\uD83C\uDDE9\uD83C\uDDEA", "欧洲", false),
            new RegionItem("FR", "法国", "France", "\uD83C\uDDEB\uD83C\uDDF7", "欧洲", false),
            new RegionItem("NL", "荷兰", "Netherlands", "\uD83C\uDDF3\uD83C\uDDF1", "欧洲", false),
            new RegionItem("IT", "意大利", "Italy", "\uD83C\uDDEE\uD83C\uDDF9", "欧洲", false),
            new RegionItem("ES", "西班牙", "Spain", "\uD83C\uDDEA\uD83C\uDDF8", "欧洲", false),
            new RegionItem("CH", "瑞士", "Switzerland", "\uD83C\uDDE8\uD83C\uDDED", "欧洲", false),
            new RegionItem("SE", "瑞典", "Sweden", "\uD83C\uDDF8\uD83C\uDDEA", "欧洲", false),
            new RegionItem("PL", "波兰", "Poland", "\uD83C\uDDF5\uD83C\uDDF1", "欧洲", false),
            new RegionItem("PT", "葡萄牙", "Portugal", "\uD83C\uDDF5\uD83C\uDDF9", "欧洲", false),
            new RegionItem("IE", "爱尔兰", "Ireland", "\uD83C\uDDEE\uD83C\uDDEA", "欧洲", false),
            new RegionItem("RU", "俄罗斯", "Russia", "\uD83C\uDDF7\uD83C\uDDFA", "欧洲", false),
            // 美洲与大洋洲
            new RegionItem("CA", "加拿大", "Canada", "\uD83C\uDDE8\uD83C\uDDE6", "美洲", false),
            new RegionItem("AU", "澳大利亚", "Australia", "\uD83C\uDDE6\uD83C\uDDFA", "大洋洲", false),
            new RegionItem("NZ", "新西兰", "New Zealand", "\uD83C\uDDF3\uD83C\uDDFF", "大洋洲", false),
            new RegionItem("BR", "巴西", "Brazil", "\uD83C\uDDE7\uD83C\uDDF7", "美洲", false),
            new RegionItem("MX", "墨西哥", "Mexico", "\uD83C\uDDF2\uD83C\uDDFD", "美洲", false),
            new RegionItem("AR", "阿根廷", "Argentina", "\uD83C\uDDE6\uD83C\uDDF7", "美洲", false),
            new RegionItem("ZA", "南非", "South Africa", "\uD83C\uDDFF\uD83C\uDDE6", "非洲", false),
            new RegionItem("CN", "中国大陆", "China", "\uD83C\uDDE8\uD83C\uDDF3", "亚洲", false)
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
            new CarrierItem("TW", "中华电信 (Chunghwa)", "Chunghwa Telecom", "CHT", "46692"),
            new CarrierItem("TW", "台湾大哥大 (Taiwan Mobile)", "Taiwan Mobile", "TWM", "46697"),
            new CarrierItem("TW", "远传电信 (FarEasTone)", "FarEasTone", "FET", "46601"),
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
            new CarrierItem("MO", "澳门电讯 (CTM)", "CTM", "CTM", "45501"),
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
            new CarrierItem("CN", "中国移动", "China Mobile", "CMCC", "46000"),
            new CarrierItem("CN", "中国联通", "China Unicom", "CUCC", "46001"),
            new CarrierItem("CN", "中国电信", "China Telecom", "CTCC", "46011")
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
