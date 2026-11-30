package app.black9cloud.extension;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.widget.ImageView;

/**
 * The dragon emblem of BLACK 9 CLOUD, carried inside the code of the extension itself.
 *
 * The patch also copies the emblem into the resources of the app, but a resource a patch adds is
 * the first thing that goes missing when anything about the build of an app is unusual, and a
 * password screen with no emblem looks broken. These copies are always there: the white outline
 * and the black silhouette, 173 by 214 pixels, 2 KB each.
 */
final class B9CEmblem {

    private static final String WHITE_PNG =
            "iVBORw0KGgoAAAANSUhEUgAAAK0AAADWCAYAAACjSgJBAAAHe0lEQVR42u2d25LjIAwF9f8/vfs6lUpsLkdCEt1V87"
            + "SzGYM7WAgZzAAAAAAAAAAAAAAAAAAAAABAzr8v0CtQTlrEhRLSfvOXURnSj7Rv4jIqQ0ppn8SdGZUBjos7IzdA+GQM"
            + "caHsaPsk78C/AyAuwHCYMCou8gLiAqjE/TEBQ17IL+7nr42Ki7yQXlzkBamIs/yS8u9Hj/wO4oK7rKPijv4gLsge9a"
            + "OyIS6ESauQTfmDuLAUHiAulIxps4mLvMiaUlTSYjAkbDZRkRdKy0qsi7Clhf2RZoPuwlaXFWkRtry0iIuwxLaAsEYe"
            + "F2altclyQUUaKvJLM3ENUEFaG3wVxkOULHlcxC2c4ooSlgkbSKX1mPxUiJtHpWV01o+QsthWOVv3LBR3qPcN6/vrhV"
            + "3tPC9pZ6979TrU8s9kW5BWN+NPJezspFAdQ3tISzwsEqyDtKvXoRi5R6VlAUO0ELA70trhdX5FyLDzGSP959H/V8/u"
            + "VzrNaxHBM15f3SPh2xajSmmNWl5/YT2lVd8opbhv++TuPJmQdvGxeCo0iHpErnyRlRs7r9yX66T1fCx7JPwribsyIi"
            + "Lt4c75FdtZkVJA5SRN/WUnpp2I33Y633tV7JS4qmtZ2ZvsumzCSgetPOosqBzxZO7aI7NBaHBAXE9po2bT3sLu5ovJ"
            + "1YrljSod9CwyGT0KKlvfI+7mrDmq3tWj+Ho1K6DuD4QVTARWUz5Rda8qgVf+v8dm0MgqjrHMuToq4wh8qu8w9LC4lu"
            + "TNWY90lboMEitzjRzpNpPbDR8YXZuLa8LVskh51U8PZC0mr3rFzCv36xWfI2whcbOGDWZxG4Aga9LUWFVxPa+L0bXh"
            + "qJtBWAvcxgmjENdrkw1kRd7c4jK6Im4peRldkbeMuIyuiFtq1OVsXbAq4noXp2NC4dE2U07XKyeMsM1k9Xq8r7wO73"
            + "kdCNsslj0pbpSsCNt04hUtb8TfQ9oLMgUHRHJf2kXcC7IDETFm5Oci7UXprCoH5LGRBsKWEXcjQwEVhBWeAlNCWOLa"
            + "QtKaY7K+UpXXS7YCskhrAW8cZHjVfPV3kTZ5iitoOTRc2h3BkbaItOa4wnRiRxqkJYNQ4qDm3RMdkbbghMwcCk4i5F"
            + "VVjJE9uEhYmzz31hKtniEtYUG4sLviXn++F6Ps77Ag8yQMaS8T9nPikmG3Gc4/ICxInTEwimMYZavlZW2zsBxpLxPW"
            + "Em8+9yQu8SvSlqinJa1VUNpsqabT8iLuxaNsFVkRt4G0nQq9Tbz0DAlDA8WyZ3VhySIUGmUVr9OckgtxL5RW8cr4CT"
            + "Ej/i7SJgwNVPscRC8EnDiPF3sSSKvcqfBgPhVpbwoPVNJGhAYnaxmQNqG0O4sNURMhj1ickbZpGuyUtBl2ayRn21Da"
            + "LK/JRBf/YEtRabPtAB78kiRUkzZyb1hLtDqHuMWlteQljBGHmWBNYmk/Z+xKsU8sTOxcC+ImTYXtjlizM39LUJ+wkq"
            + "2glLGAtLa4cpVd2s9r3p0EIu/5hYctQU5LO5vnVW7ugVHBwpqwsCWztOq0GeIWFPbbUqvZ2WLu0X9XZRwQN3k48HTz"
            + "M8S1s38bcS8SdufmZ5JWmTtG3GThwIgYp6Xd+dte4iJvEmHfjjbaPU1mh52RGHEbCzt7JtdK3vOEtCauY0Dcw8LaxC"
            + "ZzO2mn1ZvrMUoiblNhZ15C9HxsKr5M5lQ1hrgJhH0SZfJR7p4hWemLyANUEDb4LIUZcS3wpUHlW8eIGyhthLA7o1/2"
            + "Pok+/ed6aTN1ciZpdw4PcconQ7ZRtvITKOiQa3DOyV73hfae1GKseCLWrXMzjLZMxBxH244du/MKEVVgBcTt2rkb77"
            + "2ZKn2GsA5hQndhF1bF1FkIUIrbuYN3pVXExVjpIG7nDt7YBmpZfoR1FvcGYVfj2ZXPIixwFrd7ByulHfk8hA24cQg7"
            + "t2I1UpaJsI438BZhVaPs02cjbMBNzFLE4nFNEdkTtkk6LEwWSRUii4q/l9uGZU1H9c3ti1IIC3eM5m4lfarXa5AWWV"
            + "2Lp9XvgyEswrq/Abz7NxEWYd12Z/E4vRFhEVZeb+p5zCjCImzYYcse4QZ38WJpq8mKsAiLrIC0HrExdw1hUwh7Ys8w"
            + "aCat6lyubJvbQRNpZ4VFUkgl7czrPMgGx6W9/R00aCgtwkIqaUdWxZAWkBZgVdqZ026QFkpJi7hQQmajHBAqjsBGaS"
            + "B0FRd5IWXMS7gAZSdrxkkvUD3TgLRQVl56CAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAKAO3fcOuGFvhKv2"
            + "f7hhwwva2Fhaa7gf1q/20cYmje3Y4Kc23nAfWz4+nqSt9rgZ3Qa/8j5gN7RxurGVG4y0TaW1zRO6u7axmrSd2/gY99"
            + "jCkfLcUNp47LGyImy18KBb+25p42s8ZBMnfXdqH20sLG7Hb+fKDe2Q5rLOBwWOPlq4obQxdWPf0iZd2thd2k5tfGzs"
            + "yEJD5SfJyGJK9adlxzZ+bezIKll1aTu275Y2Ps4+u53N9dSGLtVQN7TxLWUy/TuV29hV2m5tBAAAAACI5D+hgdhir1"
            + "YFDQAAAABJRU5ErkJggg==";;

    private static final String BLACK_PNG =
            "iVBORw0KGgoAAAANSUhEUgAAAK0AAADWCAYAAACjSgJBAAAFBUlEQVR42u3d3Y7jIAxAYb//S7P3I81sm/Bjm+9Ic7"
            + "PqpmBOXENIEgEAAAAAAAAAAAAAAAAAQGWGEIC4wCZpB7nRUdxBXBAXmCTtX2IO4oK4wAFxyQviArPEHQ8/AxwXdxAX"
            + "XcUlL1KKO778DJBG3E//gG3iERcls+TMP6CkyABxQVTigqjkRRdZyYvSwpKXrKQFYUkLwpKWsMRFOWFni5zhpEFDYV"
            + "dIlDG7Q6nwWA4lBMoIq/ZFuQy7og2z+gDSbmvHKvmfzgXwYMZ/U5adWZKcjP21GfHGLDtz4ve0fTgUuAoTmZVLbKfj"
            + "L8s2lfatfH/dYJlhDAjbXNoZWfNNu0m74WdxtbCj2Ik8o82W0DZMIFZLW03cIG2PTBuNpF3dLsJumvV+O0HpIG6QNl"
            + "8mmXHs6pOyEyUCaQ8GaYW0o7GwatmkZ3i1yVmGyRcOB8/WP9m1XCDtXZVdj8qbfcN2x9jhUPC73z1A1qbydrz9RXZt"
            + "Lu7Mq2UZRCHrJfKueGfCbnlk10vEzVo27HwACIi7RV63k5N32WuVVohLWOKWEFcpQN4y4squxC0lr+xK3jLiyq4olX"
            + "UJizLizj4miLtk7XRFuwjbUNZVP+/fHDc2tAPNMutJccmKV2XAbnl3fB8uqFt3i7Tj0i4umGTFJnl3HRcXrQqsEuxk"
            + "7Yzmy1jZxX26QoEiwr6VL5u8/2uPuraosB3LhW9WQmTbQsJ2LReelAOkVd8uXVl4kj1JS9i0D/cI0hK20ouan3zPp2"
            + "UTLhR2pbxvjv3z/+ISYbNIO0hL2grCvhUXsuzRidjTSRguE3YkEfbphQXIsseFtTmGsKUeuvxkYzkuE3YkF/Y3cUHa"
            + "tLK6tYawpTeAy7KkPfrIeuJeKm1clF3J20TYuFxY4haSNiZk2VNyEfdCaWNClj0hZsi2hM0s7exfBuIWlXbGasJueX"
            + "avAaPhEtiu0uDUejNxSTt1/8IOaUHaJZeBY1M70EDaVbJ8e9wgLmmrCLuzxkVxaVeIMVM44pJ2aR0bG06CIO190sYD"
            + "YU+cADPKDeI2EPdN+RCRY89CxJrVChSQ9umVq+zS/myzUuHyddvT0saCE43ETWT9a2NLZmlXxQCFhI2HE7eT0s5ecU"
            + "ABYX8b/Ax17bffTdyLhH0z+Jmknbl2jISyfnJnwUlp33w3cZsLG/F+cT8WDfibTEzcxsJ+Iu6pgZ25husycHFhv3nI"
            + "XBwezEx7I5BQ2L8mZacH8M3+iJl1NxIK2y0WQdzaws6eIFWJBXEvF7ZiTFbEkrgbhB0Xx0ZMZdny0oprAXHFxaS2nL"
            + "jiIqalpBUXMS0nrpisWz7DhjqOtPNLDGwcKLEgbbrBEoO5L6fG4kFz4n4fC8IeHDgn7fN4EJa0ZUqD346LDQMoy86R"
            + "jrCwegLCkhbLZSIsSmW8FRMkwmKbqDOXogiLdJk1wj4LHJB11/cBr4XNfmKAsMeeXQuUEBYoIyxQQlogvbDAa2mDbO"
            + "gkLJBK2v+VC0AqaYO06CYtkEraIC1ICyRZVQBKSUtcyLYAcQHigrwAeQEAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA"
            + "AID2z8MaxrBfZ4c+6qPO5uufPjbs7DCg+phd0I5v6L7hDeTXvWXdgOpja3G79zH0sU+nbyiH9JG0BlQfz/+0GFB9LL"
            + "FE0lnauEDauEXaT/+9S//0sXBnZ3ymch/HBePo/WoAAAAAACAB/wAS0cGeFEgXvgAAAABJRU5ErkJggg==";;

    private static Bitmap white;
    private static Bitmap black;

    private B9CEmblem() {
    }

    /**
     * Puts the emblem on an image view: the first of the two named resources of the app that it
     * has, and otherwise the copy in this class, white on a dark background and black on a light
     * one.
     *
     * @return False if there is no emblem at all, so the caller leaves the space out.
     */
    static boolean showOn(ImageView view, String firstResource, String secondResource, boolean onDarkBackground) {
        int id = B9CCrypto.resourceId(view.getContext(), firstResource, 0);
        if (id == 0) {
            id = B9CCrypto.resourceId(view.getContext(), secondResource, 0);
        }
        if (id != 0) {
            try {
                view.setImageResource(id);
                return true;
            } catch (Exception ignored) {
                // Fall through to the copy in this class.
            }
        }

        Bitmap emblem = onDarkBackground ? white() : black();
        if (emblem == null) {
            emblem = onDarkBackground ? black() : white();
        }
        if (emblem == null) {
            return false;
        }
        view.setImageBitmap(emblem);
        return true;
    }

    /** @return The white outline, or null if the device cannot decode it. */
    static Bitmap white() {
        Bitmap cached = white;
        if (cached == null) {
            cached = white = decode(WHITE_PNG);
        }
        return cached;
    }

    /** @return The black silhouette, or null if the device cannot decode it. */
    static Bitmap black() {
        Bitmap cached = black;
        if (cached == null) {
            cached = black = decode(BLACK_PNG);
        }
        return cached;
    }

    private static Bitmap decode(String encoded) {
        try {
            byte[] bytes = android.util.Base64.decode(encoded, android.util.Base64.DEFAULT);
            return BitmapFactory.decodeByteArray(bytes, 0, bytes.length);
        } catch (Exception ignored) {
            return null;
        }
    }
}
