package org.bibletoday.app;

import android.net.Uri;

/** Links to the Korean Bible Society's own reader. Book order matches the local canon. */
final class OfficialBible {
    private static final String HOST = "bible.bskorea.or.kr";
    private static final String READER = "https://" + HOST + "/bible/";
    private static final String[] BOOKS = (
            "GEN EXO LEV NUM DEU JOS JDG RUT 1SA 2SA 1KI 2KI 1CH 2CH EZR NEH EST JOB PSA PRO "
            + "ECC SNG ISA JER LAM EZK DAN HOS JOL AMO OBA JON MIC NAM HAB ZEP HAG ZEC MAL "
            + "MAT MRK LUK JHN ACT ROM 1CO 2CO GAL EPH PHP COL 1TH 2TH 1TI 2TI TIT PHM "
            + "HEB JAS 1PE 2PE 1JN 2JN 3JN JUD REV").split(" ");

    enum Edition {
        NKRV("개역개정", "NKRV"),
        RNKSV("새번역", "RNKSV");

        final String title;
        final String route;

        Edition(String title, String route) {
            this.title = title;
            this.route = route;
        }

        String url(int book, int chapter) {
            return readerUrl(route, book, chapter);
        }
    }

    static String parallelUrl(int book, int chapter) {
        return readerUrl(Edition.NKRV.route + "," + Edition.RNKSV.route, book, chapter);
    }

    static boolean isOfficialPage(Uri uri) {
        return uri != null && "https".equals(uri.getScheme()) && HOST.equalsIgnoreCase(uri.getHost())
                && uri.getUserInfo() == null && (uri.getPort() == -1 || uri.getPort() == 443);
    }

    private static String readerUrl(String versions, int book, int chapter) {
        return READER + versions + "/" + BOOKS[book - 1] + "." + chapter;
    }

    private OfficialBible() {}
}
