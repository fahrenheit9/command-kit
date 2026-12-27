package ovh.fahrenheit.commandkit.spring;

/** Keeps optional instrumentation dependencies out of the scanner. */
interface ValidationInstrumentation {

    void observeValidation(Runnable check);
}
