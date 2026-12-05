/*
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *    http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package org.httprpc.kilo.beans;

import org.httprpc.kilo.Name;
import org.httprpc.kilo.Required;
import org.w3c.dom.Document;

import java.io.IOException;
import java.lang.classfile.ClassFile;
import java.lang.reflect.Array;
import java.lang.reflect.Constructor;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Proxy;
import java.lang.reflect.Type;
import java.math.BigDecimal;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.Period;
import java.util.AbstractList;
import java.util.AbstractMap;
import java.util.AbstractSet;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.SequencedMap;
import java.util.SequencedSet;
import java.util.Set;
import java.util.SortedMap;
import java.util.SortedSet;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;

import static org.httprpc.kilo.util.Collections.*;
import static org.httprpc.kilo.util.Iterables.*;
import static org.httprpc.kilo.util.Optionals.*;

/**
 * Provides access to Java bean properties and record components via the
 * {@link Map} interface.
 */
public class BeanAdapter extends AbstractMap<String, Object> {
    /**
     * Represents a bean property or record component.
     */
    public static class Property {
        private String name;
        private Method accessor;
        private Method mutator;

        private Property(String name, Method accessor, Method mutator) {
            this.name = name;
            this.accessor = accessor;
            this.mutator = mutator;
        }

        /**
         * Returns the name of the property.
         *
         * @return
         * The property's name.
         */
        public String getName() {
            return name;
        }

        /**
         * Returns the property's accessor.
         *
         * @return
         * The property's accessor.
         */
        public Method getAccessor() {
            return accessor;
        }

        /**
         * Returns the property's mutator.
         *
         * @return
         * The property's mutator, or {@code null} if no mutator is defined.
         */
        public Method getMutator() {
            return mutator;
        }
    }

    private static class ArrayAdapter extends AbstractList<Object> {
        Object array;
        int length;

        ArrayAdapter(Object array) {
            this.array = array;

            length = Array.getLength(array);
        }

        @Override
        public Object get(int index) {
            return adapt(Array.get(array, index));
        }

        @Override
        public int size() {
            return length;
        }

        @Override
        public Iterator<Object> iterator() {
            return new Iterator<>() {
                int i = 0;

                @Override
                public boolean hasNext() {
                    return i < length;
                }

                @Override
                public Object next() {
                    return adapt(get(i++));
                }
            };
        }
    }

    private static class IterableAdapter extends AbstractList<Object> {
        Iterable<?> iterable;

        IterableAdapter(Iterable<?> iterable) {
            this.iterable = iterable;
        }

        @Override
        public Object get(int index) {
            if (iterable instanceof List<?> list) {
                return adapt(list.get(index));
            } else {
                throw new UnsupportedOperationException("Iterable is not a list.");
            }
        }

        @Override
        public int size() {
            if (iterable instanceof Collection<?> collection) {
                return collection.size();
            } else {
                throw new UnsupportedOperationException("Iterable is not a collection.");
            }
        }

        @Override
        public Iterator<Object> iterator() {
            return new Iterator<>() {
                Iterator<?> iterator = iterable.iterator();

                @Override
                public boolean hasNext() {
                    return iterator.hasNext();
                }

                @Override
                public Object next() {
                    return adapt(iterator.next());
                }
            };
        }
    }

    private static class MapAdapter extends AbstractMap<Object, Object> {
        Map<?, ?> map;

        MapAdapter(Map<?, ?> map) {
            this.map = map;
        }

        @Override
        public Object get(Object key) {
            return adapt(map.get(key));
        }

        @Override
        public boolean containsKey(Object key) {
            return map.containsKey(key);
        }

        @Override
        public Set<Entry<Object, Object>> entrySet() {
            return new AbstractSet<>() {
                @Override
                public int size() {
                    return map.size();
                }

                @Override
                public Iterator<Entry<Object, Object>> iterator() {
                    return new Iterator<>() {
                        Iterator<? extends Entry<?, ?>> iterator = map.entrySet().iterator();

                        @Override
                        public boolean hasNext() {
                            return iterator.hasNext();
                        }

                        @Override
                        public Entry<Object, Object> next() {
                            return new Entry<>() {
                                Entry<?, ?> entry = iterator.next();

                                @Override
                                public Object getKey() {
                                    return entry.getKey();
                                }

                                @Override
                                public Object getValue() {
                                    return adapt(entry.getValue());
                                }

                                @Override
                                public Object setValue(Object value) {
                                    throw new UnsupportedOperationException();
                                }
                            };
                        }
                    };
                }
            };
        }

        @Override
        public String toString() {
            return map.toString();
        }
    }

    private static class TypedInvocationHandler implements InvocationHandler {
        Map<?, ?> map;
        Class<?> type;

        Map<String, Method> accessors = new HashMap<>();

        TypedInvocationHandler(Map<?, ?> map, Class<?> type) {
            this.map = map;
            this.type = type;

            var methods = type.getMethods();

            for (var i = 0; i < methods.length; i++) {
                var method = methods[i];

                if (method.getDeclaringClass() == Object.class) {
                    continue;
                }

                var propertyName = getPropertyName(method);

                if (propertyName == null) {
                    continue;
                }

                if (method.getParameterCount() == 0) {
                    accessors.put(propertyName, method);
                }
            }
        }

        @Override
        @SuppressWarnings("unchecked")
        public Object invoke(Object proxy, Method method, Object[] arguments) throws Throwable {
            if (method.getDeclaringClass() == Object.class) {
                try {
                    return method.invoke(this, arguments);
                } catch (IllegalAccessException | InvocationTargetException exception) {
                    throw new RuntimeException(exception);
                }
            } else if (method.isDefault()) {
                return InvocationHandler.invokeDefault(proxy, method, arguments);
            } else {
                var propertyName = getPropertyName(method);

                if (propertyName == null) {
                    throw new UnsupportedOperationException("Invalid method.");
                }

                if (method.getParameterCount() == 0) {
                    var key = getKey(method, propertyName);

                    var value = map.get(key);

                    if (method.getAnnotation(Required.class) != null && value == null) {
                        throw new UndefinedValueException(key, type);
                    }

                    return coerceGeneric(value, method.getGenericReturnType());
                } else {
                    var accessor = accessors.get(propertyName);

                    if (accessor == null) {
                        throw new UnsupportedOperationException("Missing accessor.");
                    }

                    var key = getKey(accessor, propertyName);

                    var value = arguments[0];

                    if (accessor.getAnnotation(Required.class) != null && value == null) {
                        throw new RequiredValueException(key, type);
                    }

                    ((Map<Object, Object>)map).put(key, adapt(value));

                    return null;
                }
            }
        }

        @Override
        public int hashCode() {
            return 0;
        }

        @Override
        public boolean equals(Object object) {
            if (object instanceof Proxy
                && Proxy.getInvocationHandler(object) instanceof TypedInvocationHandler typedInvocationHandler
                && type == typedInvocationHandler.type) {
                for (var entry : accessors.entrySet()) {
                    var propertyName = entry.getKey();
                    var accessor = entry.getValue();

                    var key = getKey(accessor, propertyName);

                    var type = accessor.getGenericReturnType();

                    var value1 = coerceGeneric(map.get(key), type);
                    var value2 = coerceGeneric(typedInvocationHandler.map.get(key), type);

                    if (!Objects.equals(value1, value2)) {
                        return false;
                    }
                }

                return true;
            } else {
                return false;
            }
        }

        @Override
        public String toString() {
            return map.toString();
        }
    }

    private static class UndefinedValueException extends UnsupportedOperationException {
        UndefinedValueException(String name, Class<?> type) {
            super(String.format("Value for \"%s\" in instance of %s is not defined.", name, type.getSimpleName()));
        }
    }

    private static class RequiredValueException extends IllegalArgumentException {
        RequiredValueException(String name, Class<?> type) {
            super(String.format("Value for \"%s\" defined by %s is required.", name, type.getSimpleName()));
        }
    }

    private Object bean;

    private Map<String, Property> properties;

    private static final String IS_PREFIX = "is";
    private static final String GET_PREFIX = "get";
    private static final String SET_PREFIX = "set";

    private static final Map<Class<?>, Map<String, Property>> types = new ConcurrentHashMap<>();

    /**
     * Constructs a new bean adapter.
     *
     * @param bean
     * The bean instance.
     */
    public BeanAdapter(Object bean) {
        if (bean == null) {
            throw new IllegalArgumentException();
        }

        this.bean = bean;

        var type = bean.getClass();

        if (Proxy.class.isAssignableFrom(type)) {
            var interfaces = type.getInterfaces();

            if (interfaces.length == 0) {
                throw new IllegalArgumentException("Type does not implement any interfaces.");
            }

            type = interfaces[0];
        }

        properties = getProperties(type);
    }

    /**
     * Returns the bean instance.
     *
     * @return
     * The bean instance.
     */
    public Object getBean() {
        return bean;
    }

    @Override
    public Object get(Object key) {
        if (key == null) {
            throw new IllegalArgumentException();
        }

        var property = properties.get(key);

        if (property == null) {
            return null;
        }

        Object value;
        try {
            value = property.accessor.invoke(bean);
        } catch (IllegalAccessException | InvocationTargetException exception) {
            throw coalesce(cast(exception.getCause(), RuntimeException.class), () -> new RuntimeException(exception));
        }

        if (property.accessor.getAnnotation(Required.class) != null && value == null) {
            throw new UndefinedValueException(key.toString(), bean.getClass());
        }

        return adapt(value);
    }

    @Override
    public Object put(String key, Object value) {
        if (key == null) {
            throw new IllegalArgumentException();
        }

        var property = properties.get(key);

        if (property == null || property.mutator == null) {
            throw new UnsupportedOperationException("Property is not defined or is not writable.");
        }

        if (property.accessor.getAnnotation(Required.class) != null && value == null) {
            throw new RequiredValueException(key, bean.getClass());
        }

        try {
            property.mutator.invoke(bean, coerceGeneric(value, property.mutator.getGenericParameterTypes()[0]));
        } catch (IllegalAccessException | InvocationTargetException exception) {
            throw coalesce(cast(exception.getCause(), RuntimeException.class), () -> new RuntimeException(exception));
        }

        return null;
    }

    @Override
    public boolean containsKey(Object key) {
        return properties.containsKey(key);
    }

    @Override
    public Set<Entry<String, Object>> entrySet() {
        return new AbstractSet<>() {
            @Override
            public int size() {
                return properties.size();
            }

            @Override
            public Iterator<Entry<String, Object>> iterator() {
                return new Iterator<>() {
                    Iterator<Entry<String, Property>> iterator = properties.entrySet().iterator();

                    @Override
                    public boolean hasNext() {
                        return iterator.hasNext();
                    }

                    @Override
                    public Entry<String, Object> next() {
                        var entry = iterator.next();

                        var key = entry.getKey();

                        try {
                            var property = entry.getValue();

                            var value = property.accessor.invoke(bean);

                            if (property.accessor.getAnnotation(Required.class) != null && value == null) {
                                throw new UndefinedValueException(key, bean.getClass());
                            }

                            return new SimpleImmutableEntry<>(key, adapt(value));
                        } catch (IllegalAccessException | InvocationTargetException exception) {
                            throw coalesce(cast(exception.getCause(), RuntimeException.class), () -> new RuntimeException(exception));
                        }
                    }
                };
            }
        };
    }

    /**
     * Adapts a value for loose typing. If the value is {@code null} or an
     * instance of one of the following types, it is returned as is:
     * <p>
     * <ul>
     * <li>{@link Number}</li>
     * <li>{@link Boolean}</li>
     * <li>{@link Character}</li>
     * <li>{@link CharSequence}</li>
     * <li>{@link Instant}</li>
     * <li>{@link LocalDate}</li>
     * <li>{@link LocalTime}</li>
     * <li>{@link LocalDateTime}</li>
     * <li>{@link Duration}</li>
     * <li>{@link Period}</li>
     * <li>{@link UUID}</li>
     * <li>{@link Path}</li>
     * <li>{@link Document}</li>
     * </ul>
     * <p>
     * If the value is an {@link Enum} constant, it is converted to a
     * {@link String} representing the constant's name.
     * <p>
     * If the value is an array, it is wrapped in a {@link List} that will
     * recursively adapt the array's elements.
     * <p>
     * If the value is an {@link Iterable}, it is wrapped in a {@link List}
     * that will recursively adapt the iterable's elements. If the iterable
     * implements {@link Collection}, the adapter will support the
     * {@link Collection#size()} method. If the iterable implements
     * {@link List}, the adapter will support the {@link List#get(int)}
     * method.
     * <p>
     * If the value is a {@link Map}, it is wrapped in a {@link Map} that will
     * recursively adapt the map's values.
     * <p>
     * If none of the previous conditions apply, the value is assumed to be a
     * bean and is wrapped in a {@link BeanAdapter}.
     *
     * @param value
     * The value to adapt.
     *
     * @return
     * The adapted value.
     */
    public static Object adapt(Object value) {
        if (value == null
            || value instanceof Number
            || value instanceof Boolean
            || value instanceof Character
            || value instanceof CharSequence
            || value instanceof Instant
            || value instanceof LocalDate
            || value instanceof LocalTime
            || value instanceof LocalDateTime
            || value instanceof Duration
            || value instanceof Period
            || value instanceof UUID
            || value instanceof Path
            || value instanceof Document) {
            return value;
        } else if (value instanceof Enum<?> constant) {
            try {
                var field = constant.getClass().getDeclaredField(constant.name());

                return coalesce(map(field.getAnnotation(Name.class), Name::value), constant::name);
            } catch (NoSuchFieldException exception) {
                throw new RuntimeException(exception);
            }
        } else if (value.getClass().isArray()) {
            return new ArrayAdapter(value);
        } else if (value instanceof Iterable<?> iterable) {
            return new IterableAdapter(iterable);
        } else if (value instanceof Map<?, ?> map) {
            return new MapAdapter(map);
        } else {
            return new BeanAdapter(value);
        }
    }

    /**
     * Coerces a value to a given type. If the value is already an instance of
     * the target type, it is returned as is. Otherwise, if the target type is
     * one of the following, the return value is obtained via an appropriate
     * conversion method:
     * <p>
     * <ul>
     * <li>{@link Byte} or {@code byte}</li>
     * <li>{@link Short} or {@code short}</li>
     * <li>{@link Integer} or {@code int}</li>
     * <li>{@link Long} or {@code long}</li>
     * <li>{@link Float} or {@code float}</li>
     * <li>{@link Double} or {@code double}</li>
     * <li>{@link Boolean} or {@code boolean}</li>
     * <li>{@link Character} or {@code char}</li>
     * <li>{@link String}</li>
     * <li>{@link Instant}</li>
     * <li>{@link LocalDate}</li>
     * <li>{@link LocalTime}</li>
     * <li>{@link LocalDateTime}</li>
     * <li>{@link Duration}</li>
     * <li>{@link Period}</li>
     * <li>{@link UUID}</li>
     * </ul>
     * <p>
     * If the target type is an array, the return value is an array of the same
     * length as the provided value whose elements have been coerced to the
     * array's component type.
     * <p>
     * If the target type is an {@link Enum}, the resulting value is the
     * constant whose name matches the value's string representation.
     * <p>
     * If none of the previous conditions apply, the provided value is assumed
     * to be a map. If the if the target type is a {@link Record}, the
     * resulting value is instantiated via the type's canonical constructor
     * using the entries in the map. Otherwise:
     * <p>
     * <ul>
     * <li>If the type is an interface, the return value is a proxy that maps
     * accessor and mutator methods to entries in the map. The proxy implements
     * {@link Object#equals(Object)} and delegates {@link Object#toString()} to
     * the map.</li>
     * <li>If the type is a concrete class, an instance of the type is
     * dynamically created and populated using the entries in the map.</li>
     * </ul>
     * <p>
     * For reference types, {@code null} values are returned as is. For
     * numeric, boolean, or character primitives, they are converted to 0,
     * {@code false}, or the null character.
     * <p>
     * If the target type is {@link Void} or {@code void}, {@code null} is
     * returned.
     *
     * @param <T>
     * The target type.
     *
     * @param value
     * The value to coerce.
     *
     * @param type
     * The target type.
     *
     * @return
     * The coerced value.
     */
    @SuppressWarnings("unchecked")
    public static <T> T coerce(Object value, Class<T> type) {
        return (T)coerceGeneric(value, type);
    }

    /**
     * Coerces a value to a generic type. The following parameterized types are
     * supported:
     * <p>
     * <ul>
     * <li>{@link Iterable}</li>
     * <li>{@link List}</li>
     * <li>{@link Map}</li>
     * <li>{@link SequencedMap}</li>
     * <li>{@link SortedMap}</li>
     * <li>{@link Set}</li>
     * <li>{@link SequencedSet}</li>
     * <li>{@link SortedSet}</li>
     * </ul>
     *
     * @param value
     * The value to coerce.
     *
     * @param type
     * The target type.
     *
     * @return
     * The coerced value.
     */
    public static Object coerceGeneric(Object value, Type type) {
        if (type == null) {
            throw new IllegalArgumentException();
        }

        return switch (type) {
            case Class<?> rawType -> toRawType(value, rawType);
            case ParameterizedType parameterizedType -> {
                if (value == null) {
                    yield null;
                }

                var rawType = (Class<?>)parameterizedType.getRawType();
                var actualTypeArguments = parameterizedType.getActualTypeArguments();

                if (rawType == Iterable.class) {
                    if (value instanceof Iterable<?> iterable) {
                        var elementType = actualTypeArguments[0];

                        yield mapAll(iterable, element -> coerceGeneric(element, elementType));
                    } else {
                        throw new IllegalArgumentException("Value is not an iterable.");
                    }
                } else if (rawType == List.class) {
                    if (value instanceof Collection<?> collection) {
                        var elementType = actualTypeArguments[0];

                        var genericList = new ArrayList<>(collection.size());

                        for (var element : collection) {
                            genericList.add(coerceGeneric(element, elementType));
                        }

                        yield genericList;
                    } else {
                        throw new IllegalArgumentException("Value is not a collection.");
                    }
                } else if (Map.class.isAssignableFrom(rawType)) {
                    if (value instanceof Map<?, ?> map) {
                        var keyType = actualTypeArguments[0];
                        var valueType = actualTypeArguments[1];

                        Map<Object, Object> genericMap;
                        if (rawType == Map.class) {
                            genericMap = new HashMap<>(map.size());
                        } else if (rawType == SequencedMap.class) {
                            genericMap = new LinkedHashMap<>(map.size());
                        } else if (rawType == SortedMap.class) {
                            genericMap = new TreeMap<>();
                        } else {
                            throw new IllegalArgumentException("Invalid map type.");
                        }

                        for (var entry : map.entrySet()) {
                            genericMap.put(coerceGeneric(entry.getKey(), keyType), coerceGeneric(entry.getValue(), valueType));
                        }

                        yield genericMap;
                    } else {
                        throw new IllegalArgumentException("Value is not a map.");
                    }
                } else if (Set.class.isAssignableFrom(rawType)) {
                    if (value instanceof Collection<?> collection) {
                        var elementType = actualTypeArguments[0];

                        Set<Object> genericSet;
                        if (rawType == Set.class) {
                            genericSet = new HashSet<>(collection.size());
                        } else if (rawType == SequencedSet.class) {
                            genericSet = new LinkedHashSet<>(collection.size());
                        } else if (rawType == SortedSet.class) {
                            genericSet = new TreeSet<>();
                        } else {
                            throw new IllegalArgumentException("Invalid set type.");
                        }

                        for (var element : collection) {
                            genericSet.add(coerceGeneric(element, elementType));
                        }

                        yield genericSet;
                    } else {
                        throw new IllegalArgumentException("Value is not a collection.");
                    }
                } else {
                    throw new IllegalArgumentException("Invalid parameterized type.");
                }
            }
            default -> throw new IllegalArgumentException("Invalid generic type.");
        };
    }

    private static Object toRawType(Object value, Class<?> type) {
        if (type.isInstance(value)) {
            return value;
        } else if (type == Byte.TYPE || type == Byte.class) {
            if (value == null) {
                return (type == Byte.TYPE) ? (byte)0 : null;
            } else {
                return coalesce(cast(value, Number.class), () -> new BigDecimal(value.toString())).byteValue();
            }
        } else if (type == Short.TYPE || type == Short.class) {
            if (value == null) {
                return (type == Short.TYPE) ? (short)0 : null;
            } else {
                return coalesce(cast(value, Number.class), () -> new BigDecimal(value.toString())).shortValue();
            }
        } else if (type == Integer.TYPE || type == Integer.class) {
            if (value == null) {
                return (type == Integer.TYPE) ? 0 : null;
            } else {
                return coalesce(cast(value, Number.class), () -> new BigDecimal(value.toString())).intValue();
            }
        } else if (type == Long.TYPE || type == Long.class) {
            if (value == null) {
                return (type == Long.TYPE) ? 0L : null;
            } else {
                return coalesce(cast(value, Number.class), () -> new BigDecimal(value.toString())).longValue();
            }
        } else if (type == Float.TYPE || type == Float.class) {
            if (value == null) {
                return (type == Float.TYPE) ? 0.0f : null;
            } else {
                return coalesce(cast(value, Number.class), () -> new BigDecimal(value.toString())).floatValue();
            }
        } else if (type == Double.TYPE || type == Double.class) {
            if (value == null) {
                return (type == Double.TYPE) ? 0.0 : null;
            } else {
                return coalesce(cast(value, Number.class), () -> new BigDecimal(value.toString())).doubleValue();
            }
        } else if (type == Boolean.TYPE || type == Boolean.class) {
            if (value == null) {
                return (type == Boolean.TYPE) ? Boolean.FALSE : null;
            } else if (value instanceof Number) {
                return Double.compare(((Number)value).doubleValue(), 0.0) != 0;
            } else {
                return Boolean.parseBoolean(value.toString());
            }
        } else if (type == Character.TYPE || type == Character.class) {
            if (value == null) {
                return (type == Character.TYPE) ? '\0' : null;
            } else if (value instanceof Number number) {
                return (char)number.intValue();
            } else {
                throw new IllegalArgumentException("Value is not a number.");
            }
        } else if (type == Void.TYPE || type == Void.class || value == null) {
            return null;
        } else if (type == String.class) {
            return value.toString();
        } else if (type == Instant.class) {
            if (value instanceof Number number) {
                return Instant.ofEpochMilli(number.longValue());
            } else {
                return Instant.parse(value.toString());
            }
        } else if (type == LocalDate.class) {
            return LocalDate.parse(value.toString());
        } else if (type == LocalTime.class) {
            return LocalTime.parse(value.toString());
        } else if (type == LocalDateTime.class) {
            return LocalDateTime.parse(value.toString());
        } else if (type == Duration.class) {
            if (value instanceof Number number) {
                return Duration.ofMillis(number.longValue());
            } else {
                return Duration.parse(value.toString());
            }
        } else if (type == Period.class) {
            return Period.parse(value.toString());
        } else if (type == UUID.class) {
            return UUID.fromString(value.toString());
        } else if (type == Path.class || type == Document.class) {
            throw new UnsupportedOperationException();
        } else {
            if (Number.class.isAssignableFrom(type)
                || CharSequence.class.isAssignableFrom(type)
                || Iterable.class.isAssignableFrom(type)
                || Map.class.isAssignableFrom(type)) {
                throw new IllegalArgumentException("Invalid type.");
            }

            if (type.isArray()) {
                if (value.getClass().isArray()) {
                    return toArray(new ArrayAdapter(value), type);
                } else if (value instanceof Collection<?> collection) {
                    return toArray(collection, type);
                } else {
                    throw new IllegalArgumentException("Value is not an array or collection.");
                }
            } else if (type.isEnum()) {
                return toEnum(value.toString(), type);
            } else if (value instanceof Map<?, ?> map) {
                if (type.isRecord()) {
                    return toRecord(map, type);
                } else {
                    return toBean(map, type);
                }
            } else {
                throw new IllegalArgumentException("Value is not a map.");
            }
        }
    }

    private static Object toArray(Collection<?> collection, Class<?> type) {
        var componentType = type.getComponentType();

        var array = Array.newInstance(componentType, collection.size());

        var i = 0;

        for (var element : collection) {
            Array.set(array, i++, toRawType(element, componentType));
        }

        return array;
    }

    private static Object toEnum(String value, Class<?> type) {
        var fields = type.getDeclaredFields();

        for (var i = 0; i < fields.length; i++) {
            var field = fields[i];

            if (!field.isEnumConstant()) {
                continue;
            }

            var name = coalesce(map(field.getAnnotation(Name.class), Name::value), field::getName);

            if (value.equals(name)) {
                try {
                    return field.get(null);
                } catch (IllegalAccessException exception) {
                    throw new RuntimeException(exception);
                }
            }
        }

        throw new IllegalArgumentException("Invalid value.");
    }

    private static Object toRecord(Map<?, ?> map, Class<?> type) {
        var properties = getProperties(type);

        var n = properties.size();

        var parameterTypes = new Class<?>[n];
        var arguments = new Object[n];

        var i = 0;

        for (var entry : properties.entrySet()) {
            var name = entry.getKey();

            var accessor = entry.getValue().accessor;

            var value = map.get(name);

            if (accessor.getAnnotation(Required.class) != null && value == null) {
                throw new RequiredValueException(name, type);
            }

            parameterTypes[i] = accessor.getReturnType();

            arguments[i] = coerceGeneric(value, accessor.getGenericReturnType());

            i++;
        }

        Constructor<?> constructor;
        try {
            constructor = type.getDeclaredConstructor(parameterTypes);
        } catch (NoSuchMethodException exception) {
            throw new RuntimeException(exception);
        }

        try {
            return constructor.newInstance(arguments);
        } catch (InstantiationException | IllegalAccessException  | InvocationTargetException exception) {
            throw new RuntimeException(exception);
        }
    }

    private static Object toBean(Map<?, ?> map, Class<?> type) {
        if (type.isInterface()) {
            return type.cast(Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[] {type}, new TypedInvocationHandler(map, type)));
        } else {
            Constructor<?> constructor;
            try {
                constructor = type.getConstructor();
            } catch (NoSuchMethodException exception) {
                throw new RuntimeException(exception);
            }

            Object bean;
            try {
                bean = constructor.newInstance();
            } catch (InstantiationException | IllegalAccessException | InvocationTargetException exception) {
                throw new RuntimeException(exception);
            }

            for (var entry : getProperties(type).entrySet()) {
                var name = entry.getKey();

                var property = entry.getValue();

                if (property.mutator == null) {
                    continue;
                }

                var value = map.get(name);

                if (property.accessor.getAnnotation(Required.class) != null && value == null) {
                    throw new RequiredValueException(name, type);
                }

                try {
                    property.mutator.invoke(bean, coerceGeneric(value, property.mutator.getGenericParameterTypes()[0]));
                } catch (IllegalAccessException | InvocationTargetException exception) {
                    throw new RuntimeException(exception);
                }
            }

            return bean;
        }
    }

    /**
     * Produces a generic type.
     *
     * @param rawType
     * The raw type.
     *
     * @param actualTypeArguments
     * The actual type arguments.
     *
     * @return
     * A generic type representing the given raw type and actual type
     * arguments.
     */
    public static Type genericTypeOf(Class<?> rawType, Type... actualTypeArguments) {
        if (rawType == null || rawType.getTypeParameters().length != actualTypeArguments.length) {
            throw new IllegalArgumentException();
        }

        if (actualTypeArguments.length == 0) {
            return rawType;
        } else {
            return new ParameterizedType() {
                @Override
                public Type[] getActualTypeArguments() {
                    return actualTypeArguments;
                }

                @Override
                public Type getRawType() {
                    return rawType;
                }

                @Override
                public Type getOwnerType() {
                    return null;
                }
            };
        }
    }

    /**
     * Returns the properties defined by a given bean or record type.
     *
     * @param type
     * The requested type.
     *
     * @return
     * The properties defined by the requested type.
     */
    public static Map<String, Property> getProperties(Class<?> type) {
        if (type == null) {
            throw new IllegalArgumentException();
        }

        return types.computeIfAbsent(type, BeanAdapter::computeProperties);
    }

    private static Map<String, Property> computeProperties(Class<?> type) {
        var properties = new LinkedHashMap<String, Property>();

        if (type.isRecord()) {
            var recordComponents = type.getRecordComponents();

            for (var i = 0; i < recordComponents.length; i++) {
                var recordComponent = recordComponents[i];

                var accessor = recordComponent.getAccessor();

                var name = recordComponent.getName();

                properties.put(getKey(accessor, name), new Property(name, accessor, null));
            }
        } else {
            var accessors = new LinkedHashMap<String, Method>();
            var mutatorLists = new HashMap<String, List<Method>>();

            var methodNames = new LinkedHashSet<String>();

            addMethodNames(type, methodNames);

            var methods = groupBy(iterableOf(type.getMethods()), Method::getName);

            for (var methodName : methodNames) {
                for (var method : coalesce(methods.get(methodName), () -> emptyListOf(Method.class))) {
                    if (method.getDeclaringClass() == Object.class) {
                        continue;
                    }

                    var propertyName = getPropertyName(method);

                    if (propertyName == null) {
                        continue;
                    }

                    if (method.getParameterCount() == 0) {
                        accessors.put(propertyName, method);
                    } else {
                        mutatorLists.computeIfAbsent(propertyName, key -> new LinkedList<>()).add(method);
                    }
                }
            }

            for (var entry : accessors.entrySet()) {
                var propertyName = entry.getKey();
                var accessor = entry.getValue();

                var propertyType = accessor.getReturnType();

                var mutatorList = coalesce(mutatorLists.get(propertyName), () -> emptyListOf(Method.class));

                var mutator = firstOf(filter(mutatorList, method -> method.getParameterTypes()[0] == propertyType));

                properties.put(getKey(accessor, propertyName), new Property(propertyName, accessor, mutator));
            }
        }

        return immutableMapOf(properties);
    }

    private static void addMethodNames(Class<?> type, SequencedSet<String> methodNames) {
        if (type == null) {
            return;
        }

        addMethodNames(type.getSuperclass(), methodNames);

        var interfaces = type.getInterfaces();

        for (var i = 0; i < interfaces.length; i++) {
            addMethodNames(interfaces[i], methodNames);
        }

        var typeName = type.getName().substring(type.getPackageName().length() + 1);

        try (var inputStream = type.getResourceAsStream(String.format("%s.class", typeName))) {
            var methods = ClassFile.of().parse(inputStream.readAllBytes()).methods();

            for (var methodName : mapAll(methods, method -> method.methodName().stringValue())) {
                methodNames.add(methodName);
            }
        } catch (IOException exception) {
            throw new RuntimeException(exception);
        }
    }

    private static String getPropertyName(Method method) {
        if (method.isBridge()) {
            return null;
        }

        var methodName = method.getName();
        var returnType = method.getReturnType();
        var parameterCount = method.getParameterCount();

        String prefix;
        if (methodName.startsWith(IS_PREFIX)
            && (returnType == Boolean.TYPE || returnType == Boolean.class)
            && parameterCount == 0) {
            prefix = IS_PREFIX;
        } else if (methodName.startsWith(GET_PREFIX)
            && returnType != Void.TYPE
            && parameterCount == 0) {
            prefix = GET_PREFIX;
        } else if (methodName.startsWith(SET_PREFIX)
            && returnType == Void.TYPE
            && parameterCount == 1) {
            prefix = SET_PREFIX;
        } else {
            return null;
        }

        var n = methodName.length();

        var i = prefix.length();

        if (i == n) {
            return null;
        }

        var c = methodName.charAt(i++);

        if (i == n || Character.isLowerCase(methodName.charAt(i))) {
            c = Character.toLowerCase(c);
        }

        return c + methodName.substring(i);
    }

    private static String getKey(Method accessor, String propertyName) {
        return coalesce(map(accessor.getAnnotation(Name.class), Name::value), () -> propertyName);
    }

    /**
     * Returns a function that coerces a value to a given type.
     *
     * @param <T>
     * The target type.
     *
     * @param type
     * The target type.
     *
     * @return
     * The coercion function.
     */
    public static <T> Function<Object, T> toType(Class<T> type) {
        return value -> coerce(value, type);
    }
}
