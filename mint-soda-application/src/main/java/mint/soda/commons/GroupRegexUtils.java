package mint.soda.commons;

import mint.soda.entity.GroupRegex;
import mint.soda.entity.GroupRegex.RegexItem;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class GroupRegexUtils {

    private final static List<Pattern> REGEX_LIST = List.of(
            "1920[Xx]1080", "3840[Xx]2160",
            "1080[Pp]", "720[Pp]", "4[Kk]",
            "繁", "简", "日",
            "内嵌", "内封", "外挂",
            "cht|Cht|CHT", "chs|Chs|CHS",
            "avc|Avc|AVC", "hevc|Hevc|HEVC",
            "h264|H264", "h265|H265",
            "10bit|10Bit|10BIT",
            "mp4|MP4", "mkv|MKV"
    ).stream().map(Pattern::compile).toList();

    public static <T> GroupRegex toGroupRegx(List<T> list, Function<T, String> getFun) {
        List<String> titles = list.stream()
                .map(getFun)
                .filter(java.util.Objects::nonNull)
                .distinct()
                .toList();

        Set<List<RegexItem>> regexList = new LinkedHashSet<>();
        List<String> tags = new ArrayList<>();

        for (String title : titles) {
            List<RegexItem> regexItems = new ArrayList<>();
            for (Pattern regex : REGEX_LIST) {
                Matcher matcher = regex.matcher(title);
                if (!matcher.find()) {
                    continue;
                }
                String tag = matcher.group();

                RegexItem regexItem = new RegexItem();
                regexItem.setRegex(regex.pattern())
                        .setLabel(tag);

                regexItems.add(regexItem);

                if (tags.size() < 5 && !tags.contains(tag)) {
                    tags.add(tag);
                }
            }
            if (regexItems.isEmpty()) {
                continue;
            }
            regexList.add(regexItems);
        }

        return new GroupRegex()
                .setRegexList(new ArrayList<>(regexList))
                .setTags(tags);
    }
}
