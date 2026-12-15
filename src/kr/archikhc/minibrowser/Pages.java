package kr.archikhc.minibrowser;

/** Built-in pages (home and error). They are plain HTML; links use the mini:// scheme. */
final class Pages {
    static final String BASE = "https://mini.local/";
    static final String ERR_BASE = "https://mini.local/err";

    private Pages() { }

    static String esc(String s) {
        if (s == null) return "";
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;");
    }

    private static final String CSS =
            "html,body{margin:0;min-height:100%;background:#0e121a;color:#eef2f8;font-family:sans-serif}"
            + "body{display:flex;flex-direction:column;align-items:center;min-height:100vh}"
            + "header{text-align:center;margin:3vh 0 2vh}"
            + "#time{font-size:min(17vw,22vh);font-weight:200;line-height:1}"
            + "#date{font-size:min(4vw,4.5vh);color:#9fb2cc;margin-top:1vh}"
            + "main{display:grid;grid-template-columns:repeat(auto-fill,minmax(170px,1fr));gap:14px;width:min(1100px,92vw);margin-bottom:24px}"
            + "a.t{display:flex;align-items:center;justify-content:center;text-align:center;color:inherit;text-decoration:none;"
            + "font-size:19px;background:#1c2433;border:2px solid transparent;border-radius:14px;min-height:86px;padding:10px;"
            + "overflow:hidden;word-break:break-all}"
            + "a.t:focus,a.t:active{background:#175ea8;border-color:#7fc0ff;outline:none}"
            + "a.s{background:transparent;border-color:#2b374c}"
            + "footer{margin-top:auto;padding:14px;font-size:13px;color:#6f819c;text-align:center;line-height:1.6}";

    static String home(Prefs p, String version) {
        StringBuilder b = new StringBuilder(2048);
        b.append("<!DOCTYPE html><html lang=\"ko\"><head><meta charset=\"utf-8\">")
                .append("<meta name=\"viewport\" content=\"width=device-width,initial-scale=1\">")
                .append("<title>Mini Browser</title><style>").append(CSS).append("</style></head><body>")
                .append("<header><div id=\"time\"></div><div id=\"date\"></div></header><main>");
        for (int i = 0; i < p.sites.size(); i++) {
            b.append("<a class=\"t\" href=\"mini://open/").append(i).append("\">")
                    .append(esc(p.sites.get(i).name)).append("</a>");
        }
        b.append("<a class=\"t s\" href=\"mini://add\">＋ 사이트 등록</a>")
                .append("<a class=\"t s\" href=\"mini://sites\">사이트 관리</a>")
                .append("<a class=\"t s\" href=\"mini://perm\">권한 점검</a>")
                .append("<a class=\"t s\" href=\"mini://settings\">설정</a>")
                .append("<a class=\"t s\" href=\"mini://help\">도움말</a></main>");
        if (p.sites.isEmpty()) {
            b.append("<p style=\"color:#9fb2cc;text-align:center;padding:0 20px\">")
                    .append("아직 등록한 사이트가 없습니다. [사이트 등록]을 눌러 주소를 넣으세요.</p>");
        }
        b.append("<footer>메뉴 열기: 화면 모서리 ☰ 버튼 · 네 모서리 중 한 곳을 5번 빠르게 터치 · 키보드 F10<br>")
                .append("Mini Browser v").append(esc(version)).append(" (Freeware) · ")
                .append(esc(Config.AUTHOR)).append("<br>").append(esc(p.blog)).append("</footer>")
                .append("<script>var s='';function k(){var d=new Date(),t=('0'+d.getHours()).slice(-2)+':'+('0'+d.getMinutes()).slice(-2);")
                .append("if(t===s)return;s=t;document.getElementById('time').textContent=t;")
                .append("document.getElementById('date').textContent=d.toLocaleDateString('ko-KR',")
                .append("{year:'numeric',month:'long',day:'numeric',weekday:'long'});}k();setInterval(k,1000);</script>")
                .append("</body></html>");
        return b.toString();
    }

    static String error(String url, String message) {
        return "<!DOCTYPE html><html lang=\"ko\"><head><meta charset=\"utf-8\">"
                + "<meta name=\"viewport\" content=\"width=device-width,initial-scale=1\"><style>" + CSS
                + "body{justify-content:center;text-align:center;padding:20px;box-sizing:border-box}"
                + "p{color:#9fb2cc;word-break:break-all}</style></head><body>"
                + "<h2>페이지를 열 수 없습니다</h2><p>" + esc(url) + "</p><p>" + esc(message) + "</p>"
                + "<p>15초마다 자동으로 다시 시도합니다.</p><main style=\"max-width:520px\">"
                + "<a class=\"t\" href=\"mini://retry\">다시 시도</a>"
                + "<a class=\"t s\" href=\"mini://home\">홈</a></main></body></html>";
    }
}
