package org.bibletoday.app;

import android.util.Xml;

import org.json.JSONException;
import org.json.JSONObject;
import org.json.JSONTokener;
import org.xmlpull.v1.XmlPullParser;
import org.xmlpull.v1.XmlPullParserException;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Resolves user-provided channel links and reads YouTube's public upload feed. */
final class YouTube {
    private static final Pattern CHANNEL_ID = Pattern.compile("UC[A-Za-z0-9_-]{22}");
    private static final Pattern CHANNEL_NAME = Pattern.compile("[\\p{L}\\p{M}\\p{N}_.·-]{1,100}");
    private static final Pattern HOST_WITHOUT_SCHEME = Pattern.compile("(?i)^(?:(?:www|m)\\.)?youtube\\.com/");
    private static final Pattern HEAD_TAG = Pattern.compile("<(?:link|meta)\\b[^>]*>", Pattern.CASE_INSENSITIVE);
    private static final Pattern TAG_VALUE = Pattern.compile(
            "\\s+(rel|href|itemprop|content)\\s*=\\s*([\"'])(.*?)\\2", Pattern.CASE_INSENSITIVE | Pattern.DOTALL);
    private static final Pattern CHANNEL_METADATA = Pattern.compile("\"channelMetadataRenderer\"\\s*:\\s*\\{");
    private static final Pattern CHANNEL_COMMAND = Pattern.compile(
            "window\\s*\\[\\s*[\"']ytCommand[\"']\\s*]\\s*=\\s*\\{");
    private static final Pattern VIDEO_ID = Pattern.compile("[A-Za-z0-9_-]{11}");
    private static final Pattern EXPLICIT_DATE = Pattern.compile(
            "(?<!\\d)(20\\d{2})\\s*[./년-]\\s*(\\d{1,2})\\s*[./월-]\\s*(\\d{1,2})(?!\\d)");
    private static final Pattern TITLE_PARTS = Pattern.compile("[|｜│·「」『』“”\"\\[\\]()]|\\s+[-–—:]\\s+");
    private static final String YT_NAMESPACE = "http://www.youtube.com/xml/schemas/2015";
    private static final String ATOM_NAMESPACE = "http://www.w3.org/2005/Atom";

    static final class ChannelAddress {
        final String id;
        final URI page;

        private ChannelAddress(String id, URI page) {
            this.id = id;
            this.page = page;
        }
    }

    static final class Video {
        final String id;
        final String title;
        final LocalDate date;
        final boolean strongMatch;

        Video(String id, String title, LocalDate date) {
            this(id, title, date, false);
        }

        private Video(String id, String title, LocalDate date, boolean strongMatch) {
            this.id = id;
            this.title = title;
            this.date = date;
            this.strongMatch = strongMatch;
        }
    }

    static String channelId(String input) {
        String text = input.trim();
        if (CHANNEL_ID.matcher(text).matches()) return text;
        URI uri = https(text);
        if (uri == null || !youtubeHost(uri.getHost())) return null;
        String path = uri.getPath();
        if (path == null || !path.startsWith("/channel/")) return null;
        String id = path.substring("/channel/".length()).split("/", 2)[0];
        return CHANNEL_ID.matcher(id).matches() ? id : null;
    }

    static ChannelAddress channelAddress(String input) {
        String text = input.trim();
        if (text.startsWith("@")) text = "https://www.youtube.com/" + text;
        else if (HOST_WITHOUT_SCHEME.matcher(text).find()) text = "https://" + text;

        String id = channelId(text);
        if (id != null) return new ChannelAddress(id, null);
        URI uri = https(text);
        if (uri == null || !youtubeHost(uri.getHost())) return null;
        String[] parts = uri.getPath().split("/");
        if (parts.length < 2) return null;
        String route = parts[1];
        String path;
        if (route.startsWith("@") && validChannelName(route.substring(1))) {
            path = "/" + route;
        } else if (parts.length >= 3 && ("c".equals(route) || "user".equals(route))
                && validChannelName(parts[2])) {
            path = "/" + route + "/" + parts[2];
        } else {
            return null;
        }
        try {
            return new ChannelAddress(null, new URI("https", "www.youtube.com", path, null));
        } catch (URISyntaxException invalid) {
            return null;
        }
    }

    private static boolean validChannelName(String value) {
        return !".".equals(value) && !"..".equals(value) && CHANNEL_NAME.matcher(value).matches();
    }

    static String resolveChannel(ChannelAddress entered) throws IOException {
        ChannelAddress address = entered;
        for (int hop = 0; hop < 4; hop++) {
            if (address.id != null) return address.id;
            HttpURLConnection connection = (HttpURLConnection) new URL(address.page.toASCIIString()).openConnection();
            connection.setInstanceFollowRedirects(false);
            connection.setConnectTimeout(8000);
            connection.setReadTimeout(8000);
            connection.setRequestProperty("Accept", "text/html");
            try {
                int code = connection.getResponseCode();
                if (code == 301 || code == 302 || code == 303 || code == 307 || code == 308) {
                    String location = connection.getHeaderField("Location");
                    if (location == null) return null;
                    address = redirectedChannel(address.page, location);
                    if (address == null) return null;
                    continue;
                }
                if (code == 404 || code == 410) return null;
                if (code != HttpURLConnection.HTTP_OK) throw new IOException("YouTube channel HTTP " + code);
                try (InputStream input = connection.getInputStream()) {
                    ByteArrayOutputStream html = new ByteArrayOutputStream();
                    byte[] chunk = new byte[8192];
                    int maximum = 2 * 1024 * 1024;
                    while (html.size() < maximum) {
                        int count = input.read(chunk, 0, Math.min(chunk.length, maximum - html.size()));
                        if (count == -1) break;
                        if (Thread.currentThread().isInterrupted()) throw new IOException("Channel lookup interrupted");
                        html.write(chunk, 0, count);
                    }
                    return channelIdFromMetadata(new String(html.toByteArray(), StandardCharsets.UTF_8));
                }
            } catch (IllegalArgumentException invalidRedirect) {
                return null;
            } finally {
                connection.disconnect();
            }
        }
        return null;
    }

    static ChannelAddress redirectedChannel(URI from, String location) {
        URI target = https(from.resolve(location).toString());
        if (target == null || !youtubeHost(target.getHost())) return null;
        ChannelAddress checked = channelAddress(target.toString());
        if (checked == null || checked.id != null) return checked;
        // Use YouTube's redirected host instead of normalizing back to the starting host.
        return new ChannelAddress(null, target);
    }

    static String channelIdFromMetadata(String html) {
        int headEnd = html.indexOf("</head>");
        if (headEnd != -1) {
            Matcher tags = HEAD_TAG.matcher(html.substring(0, headEnd));
            while (tags.find()) {
                Map<String, String> attributes = new LinkedHashMap<>();
                Matcher values = TAG_VALUE.matcher(tags.group());
                while (values.find()) attributes.put(values.group(1).toLowerCase(Locale.ROOT), values.group(3));
                String relation = attributes.get("rel");
                String address = attributes.get("href");
                if (address != null && "canonical".equalsIgnoreCase(relation)) {
                    String id = channelId(address);
                    if (id != null) return id;
                }
                if (address != null && "alternate".equalsIgnoreCase(relation)) {
                    String id = channelIdFromFeedLink(address);
                    if (id != null) return id;
                }
                String property = attributes.get("itemprop");
                String content = attributes.get("content");
                if (("channelId".equalsIgnoreCase(property) || "identifier".equalsIgnoreCase(property))
                        && content != null && CHANNEL_ID.matcher(content).matches()) return content;
            }
        }
        JSONObject command = metadataObject(html, CHANNEL_COMMAND);
        if (command != null) {
            JSONObject metadata = command.optJSONObject("commandMetadata");
            JSONObject page = metadata == null ? null : metadata.optJSONObject("webCommandMetadata");
            JSONObject endpoint = command.optJSONObject("browseEndpoint");
            if (page != null && endpoint != null && "WEB_PAGE_TYPE_CHANNEL".equals(page.optString("webPageType"))) {
                String id = endpoint.optString("browseId");
                if (CHANNEL_ID.matcher(id).matches()) return id;
            }
        }
        JSONObject renderer = metadataObject(html, CHANNEL_METADATA);
        if (renderer != null) {
            String id = renderer.optString("externalId");
            if (CHANNEL_ID.matcher(id).matches()) return id;
        }
        return null;
    }

    private static JSONObject metadataObject(String html, Pattern pattern) {
        Matcher marker = pattern.matcher(html);
        if (marker.find()) {
            try {
                Object value = new JSONTokener(html.substring(marker.end() - 1)).nextValue();
                if (value instanceof JSONObject) return (JSONObject) value;
            } catch (JSONException incomplete) {
                // On an unfamiliar page, leave the saved channel as-is.
            }
        }
        return null;
    }

    private static String channelIdFromFeedLink(String address) {
        URI uri = https(address.replace("&amp;", "&"));
        if (uri == null || !youtubeHost(uri.getHost())
                || !"/feeds/videos.xml".equals(uri.getPath()) || uri.getRawQuery() == null) return null;
        for (String part : uri.getRawQuery().split("&")) {
            if (part.startsWith("channel_id=")) {
                String id = part.substring("channel_id=".length());
                if (CHANNEL_ID.matcher(id).matches()) return id;
            }
        }
        return null;
    }

    static String videoId(String input) {
        String text = input.trim();
        if (VIDEO_ID.matcher(text).matches()) return text;
        URI uri = https(text);
        if (uri == null) return null;
        String id = null;
        String path = uri.getPath();
        if (path == null || path.isEmpty()) return null;
        if ("youtu.be".equalsIgnoreCase(uri.getHost())) {
            id = path.substring(1);
        } else if (youtubeHost(uri.getHost())) {
            if (path.equals("/watch") && uri.getRawQuery() != null) {
                for (String field : uri.getRawQuery().split("&")) {
                    if (field.startsWith("v=")) {
                        id = field.substring(2);
                        break;
                    }
                }
            } else if (path.startsWith("/live/") || path.startsWith("/shorts/")) {
                id = path.substring(path.lastIndexOf('/') + 1);
            }
        }
        return id != null && VIDEO_ID.matcher(id).matches() ? id : null;
    }

    private static URI https(String text) {
        try {
            URI uri = new URI(text);
            return "https".equalsIgnoreCase(uri.getScheme()) && uri.getHost() != null
                    && uri.getUserInfo() == null && (uri.getPort() == -1 || uri.getPort() == 443)
                    ? uri : null;
        } catch (URISyntaxException invalid) {
            return null;
        }
    }

    private static boolean youtubeHost(String host) {
        return "youtube.com".equalsIgnoreCase(host) || "www.youtube.com".equalsIgnoreCase(host)
                || "m.youtube.com".equalsIgnoreCase(host);
    }

    static String watchUrl(String videoId) {
        return "https://www.youtube.com/watch?v=" + videoId;
    }

    static List<Video> uploads(String channel, ZoneId zone) throws IOException {
        if (!CHANNEL_ID.matcher(channel).matches()) throw new IOException("Invalid channel ID");
        URL url = new URL("https://www.youtube.com/feeds/videos.xml?channel_id=" + channel);
        HttpURLConnection connection = (HttpURLConnection) url.openConnection();
        connection.setInstanceFollowRedirects(false);
        connection.setConnectTimeout(8000);
        connection.setReadTimeout(8000);
        connection.setRequestProperty("Accept", "application/atom+xml, application/xml, text/xml");
        try {
            if (connection.getResponseCode() != HttpURLConnection.HTTP_OK) {
                throw new IOException("YouTube feed HTTP " + connection.getResponseCode());
            }
            try (InputStream in = connection.getInputStream()) {
                ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                byte[] chunk = new byte[8192];
                int size;
                while ((size = in.read(chunk)) != -1) {
                    if (bytes.size() + size > 1024 * 1024 || Thread.currentThread().isInterrupted()) {
                        throw new IOException("Invalid or interrupted feed");
                    }
                    bytes.write(chunk, 0, size);
                }
                return parse(new ByteArrayInputStream(bytes.toByteArray()), channel, zone);
            }
        } finally {
            connection.disconnect();
        }
    }

    static List<Video> parse(InputStream in, String expectedChannel, ZoneId zone) throws IOException {
        try {
            XmlPullParser parser = Xml.newPullParser();
            parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, true);
            parser.setFeature(XmlPullParser.FEATURE_PROCESS_DOCDECL, false);
            parser.setInput(in, null);
            String feedChannel = null;
            Map<String, Video> videos = new LinkedHashMap<>();
            int event;
            while ((event = parser.next()) != XmlPullParser.END_DOCUMENT) {
                if (event != XmlPullParser.START_TAG) continue;
                int depth = parser.getDepth();
                String ns = parser.getNamespace();
                String name = parser.getName();
                if (depth == 1 && (!"feed".equals(name) || !ATOM_NAMESPACE.equals(ns))) {
                    throw new IOException("Unknown feed format");
                }
                if (depth == 2 && "channelId".equals(name) && YT_NAMESPACE.equals(ns)) {
                    feedChannel = parser.nextText();
                    // The feed-level ID is bare on some channels and includes yt:channel: on others.
                    if (feedChannel.startsWith("yt:channel:")) feedChannel = feedChannel.substring(11);
                    if (feedChannel.length() == 22) feedChannel = "UC" + feedChannel;
                } else if (depth == 2 && "entry".equals(name) && ATOM_NAMESPACE.equals(ns)) {
                    Video item = readEntry(parser, expectedChannel, zone);
                    if (item != null) videos.putIfAbsent(item.id, item);
                }
            }
            if (!expectedChannel.equals(feedChannel)) throw new IOException("Feed channel does not match");
            return new ArrayList<>(videos.values());
        } catch (XmlPullParserException | DateTimeException error) {
            throw new IOException("Unreadable YouTube feed", error);
        }
    }

    private static Video readEntry(XmlPullParser parser, String channel, ZoneId zone)
            throws XmlPullParserException, IOException {
        String id = "", entryChannel = "", title = "", published = "";
        int event;
        while ((event = parser.next()) != XmlPullParser.END_DOCUMENT) {
            if (event == XmlPullParser.END_TAG && parser.getDepth() == 2) break;
            if (event != XmlPullParser.START_TAG || parser.getDepth() != 3) continue;
            String ns = parser.getNamespace();
            String name = parser.getName();
            if (YT_NAMESPACE.equals(ns)) {
                if ("videoId".equals(name)) id = parser.nextText();
                if ("channelId".equals(name)) entryChannel = parser.nextText();
            } else if (ATOM_NAMESPACE.equals(ns)) {
                if ("title".equals(name)) title = parser.nextText();
                if ("published".equals(name)) published = parser.nextText();
            }
        }
        if (!channel.equals(entryChannel) || !VIDEO_ID.matcher(id).matches()
                || title.trim().isEmpty() || published.isEmpty()) return null;
        LocalDate date = OffsetDateTime.parse(published).atZoneSameInstant(zone).toLocalDate();
        return new Video(id, title, date);
    }

    static List<Video> match(Diary.Sermon sermon, Bible bible, List<Video> feed, LocalDate today) {
        List<String> references = new ArrayList<>();
        for (int ref : sermon.refs) {
            Bible.Book book = bible.book(Bible.bookOf(ref));
            String number = Bible.chapterOf(ref) + ":" + Bible.verseOf(ref);
            references.add(book.name + number);
            references.add(book.shortName + number);
        }
        return match(sermon.title, sermon.date, today, references, feed);
    }

    static List<Video> match(String title, LocalDate date, LocalDate today,
                             List<String> refs, List<Video> feed) {
        String key = normalized(title);
        List<Video> matches = new ArrayList<>();
        if (key.length() < 2) return matches;
        for (Video video : feed) {
            if (video.date.isBefore(date) || video.date.isAfter(today)
                    || video.date.isAfter(date.plusDays(6))) continue;
            String normalized = normalized(video.title);
            if (!normalized.contains(key)) continue;
            Matcher dates = EXPLICIT_DATE.matcher(video.title);
            boolean dateConflict = false;
            boolean dateMatch = false;
            while (dates.find()) {
                try {
                    LocalDate named = LocalDate.of(Integer.parseInt(dates.group(1)),
                            Integer.parseInt(dates.group(2)), Integer.parseInt(dates.group(3)));
                    if (date.equals(named)) dateMatch = true;
                    else dateConflict = true;
                } catch (DateTimeException ignored) {
                    // Unparseable text carries no date evidence.
                }
            }
            if (dateConflict && !dateMatch) continue;
            boolean segment = false;
            for (String part : TITLE_PARTS.split(video.title)) {
                if (normalized(part).equals(key)) segment = true;
            }
            boolean passage = false;
            String compactTitle = video.title.replaceAll("\\s+", "");
            for (String ref : refs) {
                if (Pattern.compile("(?<![가-힣])" + Pattern.quote(ref) + "(?!\\d)")
                        .matcher(compactTitle).find()
                        || Pattern.compile(Pattern.quote(ref) + "(?!\\d)")
                        .matcher(video.title.replaceAll("\\s+(?=\\d)", "")).find()) {
                    passage = true;
                    break;
                }
            }
            boolean strong = !dateConflict && (normalized.equals(key)
                    || segment && (key.length() >= 4 || dateMatch || passage)
                    || key.length() >= 4 && dateMatch && passage);
            if (strong || segment || key.length() >= 4 && (dateMatch || passage)) {
                matches.add(new Video(video.id, video.title, video.date, strong));
            }
        }
        return matches;
    }

    private static String normalized(String value) {
        return Normalizer.normalize(value, Normalizer.Form.NFKC).toLowerCase(Locale.ROOT)
                .replaceAll("[^\\p{L}\\p{N}]", "");
    }
}
