"""Run the packaged endpoint against a small in-memory Unreal-shaped world."""
import sys
import time
import types

ue = types.ModuleType("unreal")
sys.modules["unreal"] = ue


class Object:
    def __init__(self, name):
        self.name = name

    def get_class(self):
        return Object(type(self).__name__)

    def get_world(self):
        return world

    def get_name(self):
        return self.name

    def get_path_name(self):
        return "/Game/Test." + self.name

    def get_editor_property(self, key):
        return getattr(self, key)

    def set_editor_property(self, key, value):
        setattr(self, key, value)


class Component(Object):
    speed = property(lambda self: 600.0)


class Vector:
    def __init__(self, x, y, z):
        self.x, self.y, self.z = x, y, z


class Actor(Object):
    hp = 90
    health = property(lambda self: self.hp, lambda self, n: setattr(self, "hp", n))
    alive = property(lambda self: self.hp > 0)
    title = property(lambda self: "测试 Hero")

    def get_components_by_class(self, _):
        return [component]

    def get_actor_location(self):
        return Vector(10, 20, 30)

    get_velocity = get_actor_location
    get_actor_scale3d = get_actor_location

    def get_actor_rotation(self):
        return types.SimpleNamespace(roll=0, pitch=0, yaw=90)


world = Object("UEDPIE_0_Map")
actor = Actor("Player_0")
component = Component("Movement")
ue.Object, ue.Vector, ue.ActorComponent = Object, Vector, Component
ue.GameplayStatics = ue.SystemLibrary = ue.MathLibrary = ue
ue.Actor = ue.Pawn = Actor
ue.UnrealEditorSubsystem = object
ue.get_editor_subsystem = lambda cls: ue
ue.get_game_world = lambda: world
ue.get_game_name = lambda: "SampleGame"
ue.get_player_pawn = lambda w, n: actor
ue.ActorIterator = lambda w, cls: iter([actor, Actor("Guard_1")])
ue.find_object = lambda outer, path: actor if actor.get_path_name() == path else None
ue.get_level_viewport_camera_info = lambda: (Vector(0, 0, 0), None)
ue.find_look_at_rotation = lambda p, loc: 0
ue.set_level_viewport_camera_info = lambda p, r: None


def command(target, value):
    global world
    assert target == world and value == 'travel "测试"'
    world = Object("UEDPIE_0_Other")


def register(callback):
    ue.callback = callback
    return 1


ue.execute_console_command = command
ue.register_slate_post_tick_callback = register
ue.unregister_slate_post_tick_callback = lambda key: setattr(ue, "callback", None)
# Only the local test process writes the bootstrap to stdin.
exec(sys.stdin.read(), {})
deadline = time.monotonic() + 25
while ue.callback and time.monotonic() < deadline:
    ue.callback(0.01)
    time.sleep(0.01)
assert ue.callback is None
