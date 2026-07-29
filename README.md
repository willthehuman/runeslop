# RuneSlop

RuneSlop is a private, sideloaded RuneLite experiment that fills Draynor Village
with a persistent cast of client-side simulated players. The puppets never send
game actions, input, or packets; their movement, skilling, and chat exist only in
the local client.

## Model providers

RuneSlop has independent routine and social model lanes. Each lane can use a
tool-capable Ollama model, OpenRouter, or the deterministic local fallback.
OpenRouter is opt-in and strips account, player, world, coordinate, and equipment
context before sending a prompt.

The default Ollama endpoint is `http://127.0.0.1:11434`. RuneSlop never starts,
installs, or downloads a model. Install Ollama and pull a tool-capable model
yourself, then enter its model name in the plugin settings.

## Talking to the cast

Nearby puppets may react to public chat. Address a puppet by its full name when
asking it to act, for example `BaitTaken, follow me` or `AxeQuestion, go woodcut`.
The puppet may accept or refuse according to its personality. Following is local
and temporary, and `Name, stop following` always stops it.

Right-click a puppet to see its name in a local `Examine` entry. When several
puppets share a tile, the menu lists every puppet on that tile.

## Development

The project targets Java 11. Run the tests with:

```sh
./gradlew clean test
```

Launch the RuneLite development client with:

```sh
./gradlew run
```

This project is intentionally not suitable for RuneLite Plugin Hub distribution:
RuneLite rejects plugins that simulate content.
