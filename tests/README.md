# Side by side tests

`harness/` plays the same events to the original plugin and to the Velocity port and compares what each one did (`DiffTest`), checks they read config.yml the same way (`ConfigTest`) and checks the message colors (`TextTest`). `standin/` is a small fake of the bits of the BungeeCord API the original proxy classes use, so they run without a real proxy. `port.py` is the script that did the mechanical part of the port.

To run them you need on the classpath: the plugin jar, the Velocity API with Adventure, Guava, SnakeYAML and slf4j, and BungeeCord's three config classes (`Configuration`, `ConfigurationProvider`, `YamlConfiguration` from its `config` module, not included here). `DiffTest` expects Redis on localhost:6380 with the password `testpw`.
