package de.archaeo.ui;

/** Минимальные HTML-заготовки для WebView-карт. */
final class MapAssets {
    private MapAssets() {
    }

    static String simpleMapHtml(double lat, double lon, String name, boolean russian) {
        String safeName = name == null ? "" : name.replace("&", "&amp;")
                .replace("<", "&lt;").replace(">", "&gt;");
        double delta = 0.025;
        String bbox = (lon - delta) + "," + (lat - delta) + "," + (lon + delta) + "," + (lat + delta);
        String src = "https://www.openstreetmap.org/export/embed.html?bbox=" + bbox
                + "&layer=mapnik&marker=" + lat + "," + lon;
        return """
                <!doctype html><html><head><meta charset="utf-8">
                <style>
                  html,body { margin:0; height:100%%; background:#EDEBE3; font-family:Segoe UI,sans-serif; }
                  iframe { width:100%%; height:100%%; border:0; }
                  .caption { position:absolute; left:10px; bottom:8px; background:#fffdf5; padding:5px 9px;
                             font-size:11px; color:#2E2B22; border-radius:4px; }
                </style></head><body>
                <iframe src="%s" loading="lazy"></iframe>
                <div class="caption">%s · © OpenStreetMap contributors</div>
                </body></html>
                """.formatted(src, safeName);
    }
}
