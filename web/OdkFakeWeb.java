import java.util.function.Function;

import org.graalvm.webimage.api.JS;
import org.graalvm.webimage.api.JSString;

/**
 * The Web Image entry point: exports `globalThis.odkFake(request)`, a JSON request in, a JSON response out (see
 * `com.bluesquare.iaso.FakeJson`), then calls `globalThis.onOdkFakeReady()` when the page defined it.
 */
public class OdkFakeWeb {

    @JS(args = {"fake"}, value = """
        globalThis.odkFake = (request) => {
            const response = typeof fake === "function" ? fake(request) : fake.apply(request);
            return String(response);
        };
        if (typeof globalThis.onOdkFakeReady === "function") globalThis.onOdkFakeReady();
        """)
    private static native void export(Function<JSString, JSString> fake);

    public static void main(String[] args) {
        export(request -> JSString.of(com.bluesquare.iaso.FakeJson.run(request.asString())));
    }
}
