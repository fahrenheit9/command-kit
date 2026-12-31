package ovh.fahrenheit.commandkit.core;

import java.util.Map;

/** Supplies host attributes once per synchronous root command, including replay attempts. */
@FunctionalInterface
public interface CommandMetadataProvider {

    /** Read current host state and return a non-null map without null keys or values. Shared providers must be thread-safe. */
    Map<String, String> provide();
}
