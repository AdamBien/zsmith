package airhacks.zsmith.tools.control;

import java.net.URI;
import java.nio.channels.UnresolvedAddressException;

/// Words a failed request for the model that asked for it.
///
/// The JDK reports an unknown host as an [UnresolvedAddressException] without a message, often
/// wrapped in a `ConnectException` that has none either. Passed on as it is, the tool result reads
/// `Error: null`, which a model can neither tell from a transient failure nor report as an
/// absent page.
interface Unreachable {

    static String describe(Exception failure, URI uri) {
        for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
            if (cause instanceof UnresolvedAddressException) {
                return "Error: Host not found: " + uri.getHost();
            }
        }
        var message = failure.getMessage();
        if (message == null || message.isBlank()) {
            return "Error: " + failure.getClass().getSimpleName();
        }
        return "Error: " + message;
    }
}
