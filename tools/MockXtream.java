import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.HashMap;
import java.util.Map;
import java.util.StringJoiner;

/**
 * A tiny stand-in for an Xtream Codes server, for testing the app without a real provider.
 *
 *   java tools/MockXtream.java            (listens on 127.0.0.1:8765, login demo / demo)
 *
 * From the Android emulator the address is http://10.0.2.2:8765.
 * Replies deliberately mix numbers and strings the way real panels do.
 * Video requests are redirected to small public test clips.
 */
public class MockXtream {
    static final String HLS = "https://test-streams.mux.dev/x36xhzz/x36xhzz.m3u8";
    static final String TS_SEGMENT = "https://test-streams.mux.dev/x36xhzz/url_0/url_462/193039199_mp4_h264_aac_hd_7.ts";
    static final String MOVIE = "https://storage.googleapis.com/exoplayer-test-media-0/BigBuckBunny_320x180.mp4";
    static final String SHORT_CLIP = "https://test-videos.co.uk/vids/bigbuckbunny/mp4/h264/360/Big_Buck_Bunny_360_10s_1MB.mp4";

    static int port = 8765;

    public static void main(String[] args) throws IOException {
        if (args.length > 0) port = Integer.parseInt(args[0]);
        HttpServer server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), port), 0);
        server.createContext("/", MockXtream::handle);
        server.start();
        System.out.println("Mock Xtream server ready on http://127.0.0.1:" + port + "  (login: demo / demo)");
    }

    static void handle(HttpExchange ex) throws IOException {
        String path = ex.getRequestURI().getPath();
        Map<String, String> q = query(ex.getRequestURI().getRawQuery());
        System.out.println(ex.getRequestMethod() + " " + path + (q.containsKey("action") ? "  action=" + q.get("action") : "")
                + (q.containsKey("category_id") ? "  category_id=" + q.get("category_id") : ""));
        try {
            if (path.equals("/player_api.php")) {
                api(ex, q);
            } else if (path.startsWith("/img/")) {
                image(ex, path.substring(5).replace(".png", ""));
            } else if (path.startsWith("/live/demo/demo/")) {
                String file = path.substring("/live/demo/demo/".length());
                if (file.endsWith(".m3u8")) redirect(ex, HLS);
                else if (file.equals("101.ts")) text(ex, 404, "text/plain", "no transport stream for this channel");
                else redirect(ex, TS_SEGMENT);
            } else if (path.startsWith("/movie/demo/demo/")) {
                redirect(ex, MOVIE);
            } else if (path.startsWith("/series/demo/demo/")) {
                redirect(ex, SHORT_CLIP);
            } else {
                text(ex, 404, "text/plain", "not found");
            }
        } catch (RuntimeException e) {
            e.printStackTrace();
            text(ex, 500, "text/plain", "mock server error");
        }
    }

    static void api(HttpExchange ex, Map<String, String> q) throws IOException {
        if (!"demo".equals(q.get("username")) || !"demo".equals(q.get("password"))) {
            json(ex, "{\"user_info\":{\"auth\":0}}");
            return;
        }
        String action = q.getOrDefault("action", "");
        String category = q.get("category_id");
        switch (action) {
            case "" -> json(ex, "{\"user_info\":{\"username\":\"demo\",\"auth\":1,\"status\":\"Active\",\"exp_date\":\"1830297600\","
                    + "\"is_trial\":\"0\",\"active_cons\":\"0\",\"max_connections\":\"1\"},\"server_info\":{\"url\":\"127.0.0.1\",\"port\":\"" + port + "\"}}");
            case "get_live_categories" -> json(ex, "[{\"category_id\":\"1\",\"category_name\":\"News\",\"parent_id\":0},"
                    + "{\"category_id\":2,\"category_name\":\"Sports\",\"parent_id\":0},"
                    + "{\"category_id\":\"3\",\"category_name\":\"Everything else (300 channels)\",\"parent_id\":0},"
                    + "{\"category_id\":\"4\",\"category_name\":\"Empty category\",\"parent_id\":0}]");
            case "get_vod_categories" -> json(ex, "[{\"category_id\":\"10\",\"category_name\":\"Animation\",\"parent_id\":0},"
                    + "{\"category_id\":\"11\",\"category_name\":\"Big catalogue (120 films)\",\"parent_id\":0}]");
            case "get_series_categories" -> json(ex, "[{\"category_id\":\"20\",\"category_name\":\"Drama\",\"parent_id\":0}]");
            case "get_live_streams" -> json(ex, liveStreams(category));
            case "get_vod_streams" -> json(ex, vodStreams(category));
            case "get_series" -> json(ex, "[{\"num\":1,\"name\":\"The Long Test\",\"series_id\":900,\"cover\":\"" + img("s900") + "\","
                    + "\"plot\":\"A drama.\",\"backdrop_path\":[],\"category_id\":\"20\"},"
                    + "{\"num\":2,\"name\":\"Short Clips\",\"series_id\":\"901\",\"cover\":\"\",\"category_id\":\"20\"}]");
            case "get_series_info" -> json(ex, seriesInfo(q.getOrDefault("series_id", "900")));
            case "get_short_epg" -> json(ex, epg(q.getOrDefault("stream_id", "0")));
            default -> json(ex, "[]");
        }
    }

    static String liveStreams(String category) {
        StringJoiner out = new StringJoiner(",", "[", "]");
        if (category == null || category.equals("1")) {
            out.add(live(1, "One News HD (HLS only)", 101, "1", true));
            out.add(live(2, "World Report", 102, "1", true));
            out.add(live(3, "Channel with no logo", 103, "1", false));
        }
        if (category == null || category.equals("2")) {
            out.add(live(4, "Sports Central", 201, "2", true));
            out.add(live(5, "Match Day Extra with a very long channel name that has to be cut off somewhere", 202, "2", true));
        }
        if (category == null || category.equals("3")) {
            for (int i = 0; i < 300; i++) out.add(live(100 + i, "Channel " + (100 + i), 1000 + i, "3", i % 3 == 0));
        }
        return out.toString();
    }

    static String live(int num, String name, int id, String category, boolean logo) {
        // stream_id alternates between number and string, like real panels
        String streamId = id % 2 == 0 ? "\"" + id + "\"" : String.valueOf(id);
        return "{\"num\":" + num + ",\"name\":\"" + name + "\",\"stream_type\":\"live\",\"stream_id\":" + streamId
                + ",\"stream_icon\":\"" + (logo ? img("c" + id) : "") + "\",\"epg_channel_id\":null,\"added\":\"1700000000\","
                + "\"category_id\":\"" + category + "\",\"category_ids\":[" + category + "],\"tv_archive\":0,\"direct_source\":\"\"}";
    }

    static String vodStreams(String category) {
        StringJoiner out = new StringJoiner(",", "[", "]");
        if (category == null || category.equals("10")) {
            out.add(vod(1, "Big Buck Bunny", 5001, "10", "mp4", true));
            out.add(vod(2, "A Film Without A Poster", 5002, "10", "mkv", false));
        }
        if (category == null || category.equals("11")) {
            for (int i = 0; i < 120; i++) out.add(vod(10 + i, "Catalogue Film " + (i + 1), 6000 + i, "11", "mp4", i % 2 == 0));
        }
        return out.toString();
    }

    static String vod(int num, String name, int id, String category, String ext, boolean poster) {
        return "{\"num\":" + num + ",\"name\":\"" + name + "\",\"stream_type\":\"movie\",\"stream_id\":" + id
                + ",\"stream_icon\":" + (poster ? "\"" + img("m" + id) + "\"" : "null") + ",\"rating\":7.5,\"rating_5based\":3.8,"
                + "\"added\":\"1700000000\",\"category_id\":\"" + category + "\",\"container_extension\":\"" + ext + "\"}";
    }

    static String seriesInfo(String id) {
        StringBuilder s = new StringBuilder("{\"seasons\":[],\"info\":{\"name\":\"Series " + id + "\",\"cover\":\"" + img("s" + id)
                + "\",\"plot\":\"Two seasons of short clips, for checking that episodes play one after another.\",\"backdrop_path\":[]},\"episodes\":{");
        for (int season = 1; season <= 2; season++) {
            if (season > 1) s.append(',');
            s.append('"').append(season).append("\":[");
            for (int ep = 1; ep <= 6; ep++) {
                if (ep > 1) s.append(',');
                int epId = Integer.parseInt(id) * 100 + season * 10 + ep;
                s.append("{\"id\":\"").append(epId).append("\",\"episode_num\":").append(ep)
                        .append(",\"title\":\"Episode title ").append(ep).append("\",\"container_extension\":\"mp4\",")
                        .append(ep % 2 == 0 ? "\"info\":[]" : "\"info\":{\"plot\":\"Something happens.\",\"duration\":\"00:00:10\"}")
                        .append(",\"season\":").append(season).append('}');
            }
            s.append(']');
        }
        return s.append("}}").toString();
    }

    static String epg(String streamId) {
        if (streamId.equals("103")) return "{\"epg_listings\":[]}";
        long now = System.currentTimeMillis() / 1000;
        long start = now - (now % 1800);
        StringJoiner out = new StringJoiner(",", "{\"epg_listings\":[", "]}");
        String[] titles = {"The Current Programme", "What Comes Next", "Late Edition"};
        for (int i = 0; i < titles.length; i++) {
            out.add("{\"id\":\"" + i + "\",\"epg_id\":\"1\",\"title\":\"" + b64(titles[i]) + "\",\"lang\":\"en\","
                    + "\"description\":\"" + b64("Description of " + titles[i]) + "\",\"channel_id\":\"x\","
                    + "\"start_timestamp\":\"" + (start + i * 1800L) + "\",\"stop_timestamp\":\"" + (start + (i + 1) * 1800L) + "\"}");
        }
        return out.toString();
    }

    static String b64(String s) {
        return Base64.getEncoder().encodeToString(s.getBytes(StandardCharsets.UTF_8));
    }

    static String img(String name) {
        return "http://10.0.2.2:" + port + "/img/" + name + ".png";
    }

    /** A coloured tile with the name on it, so logos and posters are visibly distinct. */
    static void image(HttpExchange ex, String name) throws IOException {
        boolean logo = name.startsWith("c");
        int w = logo ? 160 : 200, h = logo ? 100 : 300;
        BufferedImage image = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = image.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setColor(Color.getHSBColor((Math.abs(name.hashCode()) % 360) / 360f, 0.55f, 0.65f));
        g.fillRect(0, 0, w, h);
        g.setColor(Color.WHITE);
        g.setFont(new Font("SansSerif", Font.BOLD, logo ? 26 : 30));
        g.drawString(name, 12, h / 2 + 10);
        g.dispose();
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        ImageIO.write(image, "png", bytes);
        ex.getResponseHeaders().add("Content-Type", "image/png");
        ex.sendResponseHeaders(200, bytes.size());
        ex.getResponseBody().write(bytes.toByteArray());
        ex.close();
    }

    static void json(HttpExchange ex, String body) throws IOException {
        text(ex, 200, "application/json", body);
    }

    static void text(HttpExchange ex, int status, String type, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        ex.getResponseHeaders().add("Content-Type", type);
        ex.sendResponseHeaders(status, bytes.length);
        ex.getResponseBody().write(bytes);
        ex.close();
    }

    static void redirect(HttpExchange ex, String location) throws IOException {
        ex.getResponseHeaders().add("Location", location);
        ex.sendResponseHeaders(302, -1);
        ex.close();
    }

    static Map<String, String> query(String raw) {
        Map<String, String> out = new HashMap<>();
        if (raw == null) return out;
        for (String pair : raw.split("&")) {
            int eq = pair.indexOf('=');
            if (eq > 0) out.put(URLDecoder.decode(pair.substring(0, eq), StandardCharsets.UTF_8),
                    URLDecoder.decode(pair.substring(eq + 1), StandardCharsets.UTF_8));
        }
        return out;
    }
}
