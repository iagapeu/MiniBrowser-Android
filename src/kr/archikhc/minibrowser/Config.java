package kr.archikhc.minibrowser;

/** Fixed values. Change REPO here if the GitHub repository has another name. */
final class Config {
    static final String APP_NAME = "Mini Browser";
    static final String AUTHOR = "Kim Hyun Chul (김현철)";
    static final String HOMEPAGE = "http://kimhyunchul.co.kr";
    static final String BLOG = "https://blog.naver.com/iagapeu";

    static final String REPO = "iagapeu/MiniBrowser-Android";
    static final String RAW = "https://raw.githubusercontent.com/" + REPO + "/main/";
    static final String UPDATE_JSON = RAW + "version.json";
    static final String APK_URL = RAW + "MiniBrowser.apk";

    // Public folder for the portable settings file: /sdcard/ArchiKHC/MiniBrowser/settings.json
    static final String DATA_DIR = "ArchiKHC/MiniBrowser";

    private Config() { }
}
