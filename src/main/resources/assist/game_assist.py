"""UE Editor endpoint for Game Assist v1. Operates on the in-process PIE world only."""
import hmac
import inspect
import itertools
import json
import math
import socket
import time
import unreal

PAGE = 500


def _id(obj):
    return str(hash(obj)) + ":" + obj.get_path_name()


def _find(world, key):
    _, path = key.split(":", 1)
    actor = unreal.find_object(None, path)
    if not isinstance(actor, unreal.Actor) or actor.get_world() != world or _id(actor) != key:
        raise ValueError("Actor no longer in this PIE session")
    return actor


def _scan(world, req):
    base = unreal.Pawn if req["scope"] == "pawn" else unreal.Actor
    start = max(0, int(req["offset"]))
    player = unreal.GameplayStatics.get_player_pawn(world, 0)
    for i, actor in enumerate(itertools.islice(unreal.ActorIterator(world, base), start, start + PAGE + 1)):
        if i == PAGE:
            yield dict(type="more")
            break
        yield dict(type="actor", id=_id(actor), name=actor.get_name(),
                   cls=actor.get_class().get_name(), player="1" if actor == player else "0")


def _triple(v, keys="xyz"):
    return ", ".join(format(getattr(v, k), ".8g") for k in keys)


def _field(group, key, value, kind=""):
    return dict(type="field", group=group, key=key, value=str(value)[:1024], kind=kind)


def _properties(obj, watch):
    # Never call arbitrary methods or stringify entire arrays while inspecting an object.
    names = [key for key in watch if key.isidentifier() and not key.startswith("_")]
    for name, descriptor in inspect.getmembers(type(obj), inspect.isdatadescriptor):
        if not name.startswith("_") and name not in names:
            names.append(name)
    for name in names[:256]:
        try:
            value = obj.get_editor_property(name)
            kind = {int: "int", float: "float", str: "str", bool: "bool"}.get(type(value), "")
            if kind:
                yield _field("property", name, value, kind if len(str(value)) <= 1024 else "")
            elif isinstance(value, unreal.Object):
                yield _field("property", name, value.get_path_name())
            elif isinstance(value, (unreal.Vector, unreal.Rotator)):
                yield _field("property", name, str(value))
            elif isinstance(value, (unreal.Array, unreal.Map, unreal.Set)):
                yield _field("property", name, type(value).__name__ + " [" + str(len(value)) + "]")
            elif name in watch:
                yield _field("property", name, str(value))
        except Exception as exc:
            if name in watch:
                yield _field("property", name, str(exc))


def _set(actor, obj, req):
    key, text = req["key"], req["value"]
    if req["kind"] == "vector" and obj == actor:
        a, b, c = (float(s) for s in text.split(","))
        if not all(math.isfinite(x) for x in (a, b, c)):
            raise ValueError("Expected three finite numbers")
        if key == "Location":
            actor.set_actor_location(unreal.Vector(a, b, c), False, True)
        elif key == "Rotation":
            actor.set_actor_rotation(unreal.Rotator(roll=a, pitch=b, yaw=c), True)
        elif key == "Scale":
            actor.set_actor_scale3d(unreal.Vector(a, b, c))
        else:
            raise ValueError("Unknown transform")
        return
    if not key.isidentifier() or key.startswith("_"):
        raise ValueError("Invalid property")
    previous = obj.get_editor_property(key)
    if type(previous) not in (int, float, str, bool) or type(previous).__name__ != req["kind"]:
        raise ValueError("Property type changed")
    if type(previous) is bool:
        if text.lower() not in ("true", "false", "1", "0"):
            raise ValueError("Expected true / false")
        value = text.lower() in ("true", "1")
    else:
        value = type(previous)(text)
        if type(value) is float and not math.isfinite(value):
            raise ValueError("Expected a finite number")
    obj.set_editor_property(key, value)


def _handle(req):
    editor = unreal.get_editor_subsystem(unreal.UnrealEditorSubsystem)
    world = editor.get_game_world()
    if not world:
        yield dict(type="idle")
        return
    session = _id(world)
    yield dict(type="world", id=session, name=world.get_name(), project=unreal.SystemLibrary.get_game_name())
    op = req["op"]
    if op == "list":
        yield from _scan(world, req)
        return
    if req["world"] != session:
        raise ValueError("PIE session changed")
    if op == "command":
        unreal.SystemLibrary.execute_console_command(world, req["value"])
        return
    actor = _find(world, req["actor"])
    location = actor.get_actor_location()
    if op == "focus":
        camera, _ = editor.get_level_viewport_camera_info()
        delta = unreal.Vector(location.x - camera.x, location.y - camera.y, location.z - camera.z)
        distance = max(1, math.sqrt(delta.x**2 + delta.y**2 + delta.z**2))
        pos = unreal.Vector(location.x - delta.x * 450 / distance,
                            location.y - delta.y * 450 / distance, location.z + 180)
        editor.set_level_viewport_camera_info(pos, unreal.MathLibrary.find_look_at_rotation(pos, location))
        return
    if op not in ("inspect", "set"):
        raise ValueError("Unknown operation")
    comps = actor.get_components_by_class(unreal.ActorComponent)
    obj = actor if not req["component"] else next((c for c in comps if _id(c) == req["component"]), None)
    if obj is None:
        raise ValueError("Component no longer available")
    if op == "set":
        _set(actor, obj, req)
    for c in comps:
        yield dict(type="component", id=_id(c), name=c.get_name(), cls=c.get_class().get_name())
    yield _field("object", "Class", obj.get_class().get_path_name())
    yield _field("object", "Path", obj.get_path_name())
    if obj == actor:
        yield _field("transform", "Location", _triple(actor.get_actor_location()), "vector")
        yield _field("transform", "Rotation", _triple(actor.get_actor_rotation(), ("roll", "pitch", "yaw")), "vector")
        yield _field("transform", "Scale", _triple(actor.get_actor_scale3d()), "vector")
        yield _field("transform", "Velocity", _triple(actor.get_velocity()))
    yield from _properties(obj, req.get("watch", "").split())


class _Session:
    def __init__(self, port, key, proof):
        self.sock = socket.create_connection(("127.0.0.1", port), timeout=2)
        self.sock.sendall(("UEA1 " + key + "\n").encode("ascii"))
        with self.sock.makefile("rb") as reader:
            if not hmac.compare_digest(reader.readline(100), (proof + "\n").encode("ascii")):
                self.sock.close()
                raise ValueError("Pairing failed")
        self.sock.setblocking(False)
        self.buf = bytearray()
        self.out = bytearray()
        self.tick = unreal.register_slate_post_tick_callback(self.pump)

    def close(self):
        self.sock.close()
        unreal.unregister_slate_post_tick_callback(self.tick)
        if getattr(unreal, "_game_assist_session", None) is self:
            del unreal._game_assist_session

    def pump(self, delta):
        try:
            if self.out:
                sent = self.sock.send(self.out)
                del self.out[:sent]
                return
            chunk = self.sock.recv(16384)
            if not chunk:
                self.close()
                return
            self.buf.extend(chunk)
            if len(self.buf) > 65536:
                self.close()
                return
            if not self.buf.endswith(b"\n"):
                return
            try:
                rows = list(_handle(json.loads(self.buf)))
            except Exception as exc:
                rows = [dict(type="error", message=str(exc)[:1024])]
            self.buf.clear()
            for row in rows + [dict(type="end")]:
                self.out.extend((json.dumps(row, ensure_ascii=True, separators=(",", ":")) + "\n").encode("ascii"))
        except BlockingIOError:
            pass
        except Exception:
            self.close()


def start(port, key, proof, expires):
    if time.time() > expires:
        raise RuntimeError("Pairing expired. Reconnect from Game Assist.")
    previous = getattr(unreal, "_game_assist_session", None)
    if previous:
        previous.close()
    unreal._game_assist_session = _Session(port, key, proof)
