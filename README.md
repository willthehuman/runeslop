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
