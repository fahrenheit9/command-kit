package ovh.fahrenheit.commandkit.spring;

import ovh.fahrenheit.commandkit.core.Command;
import ovh.fahrenheit.commandkit.core.CommandBus;
import ovh.fahrenheit.commandkit.core.NoResult;

import org.springframework.core.ResolvableType;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import com.fasterxml.jackson.databind.JsonNode;

/** Executes a registered command synchronously and returns its application result. */
@RestController
public final class DirectCommandController {
    private final DirectCommandTypeRegistry types;
    private final DirectCommandDecoder decoder;
    private final CommandBus commands;

    public DirectCommandController(DirectCommandTypeRegistry types, DirectCommandDecoder decoder, CommandBus commands) {
        this.types = types;
        this.decoder = decoder;
        this.commands = commands;
    }

    @PostMapping("${commandkit.http.path:/api/commands}")
    public ResponseEntity<?> dispatch(@RequestBody Envelope envelope) {
        var commandType = types.resolve(envelope.type());
        var result = commands.dispatch(decoder.decode(envelope.data(), commandType));

        if (result == NoResult.INSTANCE || (result == null && returnsVoid(commandType))) {
            return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
        }
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(result);
    }

    public record Envelope(String type, JsonNode data) {
        @Override
        public String toString() {
            return "Envelope[data redacted]";
        }
    }

    ////////////////////
    // HELPER METHODS
    ////////////////////

    private static boolean returnsVoid(Class<? extends Command<?>> commandType) {
        return ResolvableType.forClass(commandType).as(Command.class).getGeneric().resolve() == Void.class;
    }
}
