# What must survive shrinking in a release build.

# The on-phone model runtime is driven from native code, which looks its Java classes up by name.
-keep class ai.onnxruntime.** { *; }
-dontwarn ai.onnxruntime.**

# Settings and history are stored by the names of these choices, so the names must not change.
-keepclassmembers enum dev.kindly.assistant.** { *; }

# Components named in the manifest are found by name.
-keep class dev.kindly.assistant.device.AssistantService { *; }
-keep class dev.kindly.assistant.device.TalkTile { *; }
-keep class dev.kindly.assistant.device.RoutineReceiver { *; }
-keep class dev.kindly.assistant.device.BootReceiver { *; }
