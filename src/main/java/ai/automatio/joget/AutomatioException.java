package ai.automatio.joget;

/** A problem with a message that is written for the person who runs the process. */
class AutomatioException extends Exception {

    AutomatioException(String message) {
        super(message);
    }
}
