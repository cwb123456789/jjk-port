Headless test bench of the Bedrock command engine (no Minecraft needed).

    mkdir -p /tmp/h/src /tmp/h/out
    cp src/main/java/com/jujutsuenhancement/bfn/{Coords,Ctx,Engine,Ent,Host,Line,Range,Scores,Selector,Tok}.java tools/headless/*.java /tmp/h/src/
    javac -d /tmp/h/out /tmp/h/src/*.java && java -cp /tmp/h/out com.jujutsuenhancement.bfn.Main 1

`Mock` is a fake host with one creative player and an inventory; `Main` joins, runs the root functions for N ticks, right-clicks
`ds:limitless_technique` and the `limitless2..4` skills and prints tags / scores / command kinds.  It found the closed
"abilities" gate (Stun/Disabled/Camera pinned at 100) and the zero-energy burnout after the skipped menu.
