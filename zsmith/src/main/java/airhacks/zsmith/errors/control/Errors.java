package airhacks.zsmith.errors.control;

public interface Errors {

    static String summarize(Throwable t) {
        var root = rootCause(t);
        var rootClass = root.getClass().getSimpleName();
        var rootMessage = root.getMessage();
        var topMessage = t.getMessage();
        if (topMessage == null) {
            return rootMessage != null ? "%s: %s".formatted(rootClass, rootMessage) : rootClass;
        }
        if (rootMessage != null && !rootMessage.equals(topMessage)) {
            return "%s (%s: %s)".formatted(topMessage, rootClass, rootMessage);
        }
        return "%s (%s)".formatted(topMessage, rootClass);
    }

    /// The simple name of what went wrong, for a record that carries no message. A transport wraps
    /// the failure it met into one of its own, so what it carries says more than the wrapper:
    /// `HttpTimeoutException` rather than `IllegalStateException`. The outermost cause and not the
    /// root, because the JDK's `ConnectException` carries a `ClosedChannelException` nobody can act on.
    static String kind(Throwable t) {
        var cause = t.getCause();
        return (cause == null ? t : cause).getClass().getSimpleName();
    }

    static Throwable rootCause(Throwable t) {
        var cause = t;
        while (cause.getCause() != null && cause.getCause() != cause) {
            cause = cause.getCause();
        }
        return cause;
    }
}
