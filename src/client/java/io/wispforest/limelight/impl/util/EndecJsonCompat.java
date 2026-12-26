package io.wispforest.limelight.impl.util;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import com.mojang.serialization.Codec;
import com.mojang.serialization.JsonOps;
import io.wispforest.endec.Endec;
import io.wispforest.endec.format.edm.EdmElement;
import io.wispforest.endec.format.edm.EdmEndec;
import io.wispforest.endec.format.edm.EdmSerializer;
import io.wispforest.endec.format.edm.LenientEdmDeserializer;
import net.minecraft.core.Registry;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentSerialization;
import net.minecraft.resources.Identifier;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class EndecJsonCompat {
    private EndecJsonCompat() {
    }

    public static final Endec<Identifier> IDENTIFIER = Endec.STRING.xmap(Identifier::parse, Identifier::toString);

    public static final Endec<Component> COMPONENT = codecToEndec(ComponentSerialization.CODEC);

    public static <T> Endec<T> ofRegistry(Registry<T> registry) {
        return IDENTIFIER.xmap(
            id -> {
                T value = registry.getValue(id);
                if (value == null) {
                    throw new IllegalArgumentException("Unknown registry entry '" + id + "' in " + registry.key().identifier());
                }
                return value;
            },
            registry::getKey
        );
    }

    public static <T> Endec<T> codecToEndec(Codec<T> codec) {
        return EdmEndec.INSTANCE.xmap(
            edm -> codec.parse(JsonOps.INSTANCE, edmToJson(edm)).getOrThrow(IllegalStateException::new),
            value -> jsonToEdm(codec.encodeStart(JsonOps.INSTANCE, value).getOrThrow(IllegalStateException::new))
        );
    }

    public static <T> T decodeJson(Endec<T> endec, JsonElement json) {
        EdmElement<?> edm = jsonToEdm(json);
        return endec.decodeFully(LenientEdmDeserializer::of, edm);
    }

    public static <T> JsonElement encodeJson(Endec<T> endec, T value) {
        EdmElement<?> edm = endec.encodeFully(EdmSerializer::of, value);
        return edmToJson(edm);
    }

    public static EdmElement<?> jsonToEdm(JsonElement json) {
        if (json == null || json.isJsonNull()) {
            return EdmElement.EMPTY;
        }
        if (json.isJsonPrimitive()) {
            JsonPrimitive p = json.getAsJsonPrimitive();
            if (p.isBoolean()) return EdmElement.bool(p.getAsBoolean());
            if (p.isString()) return EdmElement.string(p.getAsString());
            if (p.isNumber()) {
                Number n = p.getAsNumber();
                double d = n.doubleValue();
                if (Math.floor(d) == d && !Double.isInfinite(d) && !Double.isNaN(d) && n.toString().indexOf('.') == -1 && n.toString().indexOf('e') == -1 && n.toString().indexOf('E') == -1) {
                    long l = n.longValue();
                    if (l >= Integer.MIN_VALUE && l <= Integer.MAX_VALUE) {
                        return EdmElement.i32((int) l);
                    }
                    return EdmElement.i64(l);
                }
                return EdmElement.f64(d);
            }
        }
        if (json.isJsonArray()) {
            List<EdmElement<?>> list = new ArrayList<>();
            for (JsonElement el : json.getAsJsonArray()) {
                list.add(jsonToEdm(el));
            }
            return EdmElement.sequence(list);
        }
        if (json.isJsonObject()) {
            Map<String, EdmElement<?>> map = new LinkedHashMap<>();
            for (var entry : json.getAsJsonObject().entrySet()) {
                map.put(entry.getKey(), jsonToEdm(entry.getValue()));
            }
            return EdmElement.map(map);
        }
        return EdmElement.EMPTY;
    }

    @SuppressWarnings("unchecked")
    public static JsonElement edmToJson(EdmElement<?> edm) {
        if (edm == null) return JsonNull.INSTANCE;
        return switch (edm.type()) {
            case OPTIONAL -> {
                var opt = (java.util.Optional<EdmElement<?>>) edm.value();
                yield opt.map(EndecJsonCompat::edmToJson).orElse(JsonNull.INSTANCE);
            }
            case I8, U8, I16, U16, I32, U32, I64, U64, F32, F64 -> new JsonPrimitive((Number) edm.value());
            case BOOLEAN -> new JsonPrimitive((Boolean) edm.value());
            case STRING -> new JsonPrimitive((String) edm.value());
            case BYTES -> {
                JsonArray arr = new JsonArray();
                for (byte b : (byte[]) edm.value()) arr.add(b);
                yield arr;
            }
            case SEQUENCE -> {
                JsonArray arr = new JsonArray();
                for (EdmElement<?> el : (List<EdmElement<?>>) edm.value()) arr.add(edmToJson(el));
                yield arr;
            }
            case MAP -> {
                JsonObject obj = new JsonObject();
                for (var entry : ((Map<String, EdmElement<?>>) edm.value()).entrySet()) {
                    obj.add(entry.getKey(), edmToJson(entry.getValue()));
                }
                yield obj;
            }
        };
    }
}
