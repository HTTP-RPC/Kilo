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

package org.httprpc.kilo.web.service;

import jakarta.servlet.ServletException;
import jakarta.servlet.annotation.WebServlet;
import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.Part;
import org.httprpc.kilo.Name;
import org.httprpc.kilo.Required;
import org.httprpc.kilo.beans.BeanAdapter;
import org.httprpc.kilo.io.JSONDecoder;
import org.httprpc.kilo.io.JSONEncoder;
import org.httprpc.kilo.io.TextEncoder;
import org.httprpc.kilo.web.RequestMethod;
import org.httprpc.kilo.web.ResourcePath;
import org.httprpc.kilo.xml.ElementAdapter;
import org.w3c.dom.Document;
import org.xml.sax.SAXException;

import javax.xml.transform.TransformerException;
import javax.xml.transform.dom.DOMSource;
import javax.xml.transform.stream.StreamResult;
import java.io.IOException;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.Parameter;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.Period;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.SequencedMap;
import java.util.SequencedSet;
import java.util.Set;
import java.util.SortedMap;
import java.util.SortedSet;
import java.util.TreeMap;
import java.util.UUID;

import static org.httprpc.kilo.util.Collections.*;
import static org.httprpc.kilo.util.Iterables.*;
import static org.httprpc.kilo.util.Optionals.*;

/**
 * Abstract base class for web services.
 */
public abstract class WebService extends HttpServlet {
    /**
     * Describes a service instance.
     */
    public static class ServiceDescriptor {
        private String path;

        private String name;
        private String description;

        private List<EndpointDescriptor> endpoints = new LinkedList<>();

        private Map<Class<?>, EnumerationDescriptor> enumerations = new TreeMap<>(Comparator.comparing(Class::getSimpleName));
        private Map<Class<?>, StructureDescriptor> structures = new TreeMap<>(Comparator.comparing(Class::getSimpleName));

        private ServiceDescriptor(String path, Class<? extends WebService> type) {
            this.path = path;

            name = type.getSimpleName();

            description = map(type.getAnnotation(Description.class), Description::value);
        }

        /**
         * Returns the path to the service.
         *
         * @return
         * The service path.
         */
        public String getPath() {
            return path;
        }

        /**
         * Returns the name of the service.
         *
         * @return
         * The service name.
         */
        public String getName() {
            return name;
        }

        /**
         * Returns a description of the service.
         *
         * @return
         * The service's description, or {@code null} for no description.
         */
        public String getDescription() {
            return description;
        }

        /**
         * Returns the endpoints provided by the service.
         *
         * @return
         * The service's endpoints.
         */
        public List<EndpointDescriptor> getEndpoints() {
            return endpoints;
        }

        /**
         * Returns the enumerations associated with the service.
         *
         * @return
         * The service enumerations.
         */
        public List<EnumerationDescriptor> getEnumerations() {
            return new ArrayList<>(enumerations.values());
        }

        /**
         * Returns the structures associated with the service.
         *
         * @return
         * The service structures.
         */
        public List<StructureDescriptor> getStructures() {
            return new ArrayList<>(structures.values());
        }
    }

    /**
     * Describes a service endpoint.
     */
    public static class EndpointDescriptor {
        private String path;

        private List<OperationDescriptor> operations = new LinkedList<>();

        private EndpointDescriptor(String path) {
            this.path = path;
        }

        /**
         * Returns the path to the endpoint.
         *
         * @return
         * The endpoint path.
         */
        public String getPath() {
            return path;
        }

        /**
         * Returns the operations provided by the endpoint.
         *
         * @return
         * The endpoint's operations.
         */
        public List<OperationDescriptor> getOperations() {
            return operations;
        }
    }

    /**
     * Describes a service operation.
     */
    public static class OperationDescriptor {
        private String method;
        private String identifier;

        private String description;

        private boolean deprecated;

        private TypeDescriptor produces = null;

        private List<ParameterDescriptor> pathParameters = new LinkedList<>();
        private List<ParameterDescriptor> queryParameters = new LinkedList<>();

        private ParameterDescriptor bodyParameter = null;

        private OperationDescriptor(String method, Method handler) {
            this.method = method;

            identifier = handler.getName();

            description = map(handler.getAnnotation(Description.class), Description::value);

            deprecated = handler.getAnnotation(Deprecated.class) != null;
        }

        /**
         * Returns the HTTP method used to invoke the operation.
         *
         * @return
         * The operation's HTTP method.
         */
        public String getMethod() {
            return method;
        }

        /**
         * Returns the operation's identifier.
         *
         * @return
         * The operation's identifier.
         */
        public String getIdentifier() {
            return identifier;
        }

        /**
         * Returns a description of the operation.
         *
         * @return
         * The operation's description, or {@code null} for no description.
         */
        public String getDescription() {
            return description;
        }

        /**
         * Indicates that the operation is deprecated.
         *
         * @return
         * {@code true} if the operation is deprecated; {@code false},
         * otherwise.
         */
        public boolean isDeprecated() {
            return deprecated;
        }

        /**
         * Returns the type of content produced by the operation.
         *
         * @return
         * The type of content produced by the operation, or {@code null} if
         * the operation does not return response content.
         */
        public TypeDescriptor getProduces() {
            return produces;
        }

        /**
         * Returns the number of parameters defined by the operation.
         *
         * @return
         * The operation's parameter count.
         */
        public int getParameterCount() {
            return pathParameters.size() + queryParameters.size() + (bodyParameter == null ? 0 : 1);
        }

        /**
         * Returns the path parameters defined by the operation.
         *
         * @return
         * The operation's path parameters.
         */
        public List<ParameterDescriptor> getPathParameters() {
            return pathParameters;
        }

        /**
         * Returns the query parameters defined by the operation.
         *
         * @return
         * The operation's query parameters.
         */
        public List<ParameterDescriptor> getQueryParameters() {
            return queryParameters;
        }

        /**
         * Returns the body parameter defined by the operation.
         *
         * @return
         * The operation's body parameter, or {@code null} if the operation
         * does not define a body parameter.
         */
        public ParameterDescriptor getBodyParameter() {
            return bodyParameter;
        }
    }

    /**
     * Describes a parameter.
     */
    public static class ParameterDescriptor {
        private String name;
        private String identifier;

        private String description;

        private boolean required = false;

        private TypeDescriptor type = null;

        private ParameterDescriptor(Parameter parameter) {
            var parameterName = parameter.getName();

            name = coalesce(map(parameter.getAnnotation(Name.class), Name::value), () -> parameterName);
            identifier = parameterName;

            description = map(parameter.getAnnotation(Description.class), Description::value);
        }

        /**
         * Returns the name of the parameter.
         *
         * @return
         * The parameter name.
         */
        public String getName() {
            return name;
        }

        /**
         * Returns the parameter's identifier.
         *
         * @return
         * The parameter's identifier.
         */
        public String getIdentifier() {
            return identifier;
        }

        /**
         * Returns a description of the parameter.
         *
         * @return
         * The parameter's description, or {@code null} for no description.
         */
        public String getDescription() {
            return description;
        }

        /**
         * Indicates that the parameter is required.
         *
         * @return
         * {@code true} if the parameter is required; {@code false}, otherwise.
         */
        public boolean isRequired() {
            return required;
        }

        /**
         * Returns the type of the parameter.
         *
         * @return
         * The parameter type.
         */
        public TypeDescriptor getType() {
            return type;
        }
    }

    /**
     * Describes an enumeration.
     */
    public static class EnumerationDescriptor {
        private String name;
        private String description;

        private List<ConstantDescriptor> values = new LinkedList<>();

        private EnumerationDescriptor(Class<?> type) {
            name = type.getSimpleName();

            description = map(type.getAnnotation(Description.class), Description::value);
        }

        /**
         * Returns the name of the enumeration.
         *
         * @return
         * The enumeration name.
         */
        public String getName() {
            return name;
        }

        /**
         * Returns a description of the enumeration.
         *
         * @return
         * The enumeration's description, or {@code null} for no description.
         */
        public String getDescription() {
            return description;
        }

        /**
         * Returns the values defined by the enumeration.
         *
         * @return
         * The enumeration's values.
         */
        public List<ConstantDescriptor> getValues() {
            return values;
        }
    }

    /**
     * Describes a constant.
     */
    public static class ConstantDescriptor {
        private String name;
        private String identifier;

        private String description;

        private boolean deprecated;

        private ConstantDescriptor(Field field) {
            var fieldName = field.getName();

            name = coalesce(map(field.getAnnotation(Name.class), Name::value), () -> fieldName);
            identifier = fieldName;

            description = map(field.getAnnotation(Description.class), Description::value);

            deprecated = field.getAnnotation(Deprecated.class) != null;
        }

        /**
         * Returns the name of the constant.
         *
         * @return
         * The constant name.
         */
        public String getName() {
            return name;
        }

        /**
         * Returns the constant's identifier.
         *
         * @return
         * The constant's identifier.
         */
        public String getIdentifier() {
            return identifier;
        }

        /**
         * Returns a description of the constant.
         *
         * @return
         * The constant's description, or {@code null} for no description.
         */
        public String getDescription() {
            return description;
        }

        /**
         * Indicates that the constant is deprecated.
         *
         * @return
         * {@code true} if the constant is deprecated; {@code false},
         * otherwise.
         */
        public boolean isDeprecated() {
            return deprecated;
        }
    }

    /**
     * Describes a structure.
     */
    public static class StructureDescriptor {
        private String name;
        private String description;

        private boolean concrete;

        private List<TypeDescriptor> supertypes = new LinkedList<>();
        private List<PropertyDescriptor> properties = new LinkedList<>();

        private StructureDescriptor(Class<?> type) {
            name = type.getSimpleName();

            description = map(type.getAnnotation(Description.class), Description::value);

            concrete = !type.isInterface();
        }

        /**
         * Returns the name of the structure.
         *
         * @return
         * The structure name.
         */
        public String getName() {
            return name;
        }

        /**
         * Returns a description of the structure.
         *
         * @return
         * The structure's description, or {@code null} for no description.
         */
        public String getDescription() {
            return description;
        }

        /**
         * Indicates that the structure is a concrete type.
         *
         * @return
         * {@code true} if the structure is a concrete type; {@code false},
         * otherwise.
         */
        public boolean isConcrete() {
            return concrete;
        }

        /**
         * Returns the structure's supertypes.
         *
         * @return
         * The structure's supertypes.
         */
        public List<TypeDescriptor> getSupertypes() {
            return supertypes;
        }

        /**
         * Returns the properties defined by the structure.
         *
         * @return
         * The structure's properties.
         */
        public List<PropertyDescriptor> getProperties() {
            return properties;
        }
    }

    /**
     * Describes a property.
     */
    public static class PropertyDescriptor {
        private String name;
        private String identifier;

        private String description;

        private boolean required;
        private boolean deprecated;

        private TypeDescriptor type = null;

        private PropertyDescriptor(String name, String identifier, Method accessor) {
            this.name = name;
            this.identifier = identifier;

            description = map(accessor.getAnnotation(Description.class), Description::value);

            required = accessor.getAnnotation(Required.class) != null;
            deprecated = accessor.getAnnotation(Deprecated.class) != null;
        }

        /**
         * Returns the name of the property.
         *
         * @return
         * The property name.
         */
        public String getName() {
            return name;
        }

        /**
         * Returns the property's identifier.
         *
         * @return
         * The property's identifier.
         */
        public String getIdentifier() {
            return identifier;
        }

        /**
         * Returns a description of the property.
         *
         * @return
         * The property's description, or {@code null} for no description.
         */
        public String getDescription() {
            return description;
        }

        /**
         * Indicates that the property is required.
         *
         * @return
         * {@code true} if the property is required; {@code false}, otherwise.
         */
        public boolean isRequired() {
            return required;
        }

        /**
         * Indicates that the property is deprecated.
         *
         * @return
         * {@code true} if the property is deprecated; {@code false},
         * otherwise.
         */
        public boolean isDeprecated() {
            return deprecated;
        }

        /**
         * Returns the type of the property.
         *
         * @return
         * The property's type.
         */
        public TypeDescriptor getType() {
            return type;
        }
    }

    /**
     * Describes a type.
     */
    public static class TypeDescriptor {
        private Class<?> type;
        private boolean intrinsic;

        private TypeDescriptor(Class<?> type, boolean intrinsic) {
            if (type == Byte.TYPE) {
                this.type = Byte.class;
            } else if (type == Short.TYPE) {
                this.type = Short.class;
            } else if (type == Integer.TYPE) {
                this.type = Integer.class;
            } else if (type == Long.TYPE) {
                this.type = Long.class;
            } else if (type == Float.TYPE) {
                this.type = Float.class;
            } else if (type == Double.TYPE) {
                this.type = Double.class;
            } else if (type == Boolean.TYPE) {
                this.type = Boolean.class;
            } else if (type == Character.TYPE) {
                this.type = Character.class;
            } else {
                this.type = type;
            }

            this.intrinsic = intrinsic;
        }

        /**
         * Returns the name of the type represented by the descriptor.
         *
         * @return
         * The type name.
         */
        public String getName() {
            return type.getSimpleName();
        }

        /**
         * Indicates that the type is intrinsic.
         *
         * @return
         * {@code true} if the type is intrinsic; {@code false}, otherwise.
         */
        public boolean isIntrinsic() {
            return intrinsic;
        }

        /**
         * Indicates that the type is an iterable.
         *
         * @return
         * {@code true} if the type is an iterable; {@code false}, otherwise.
         */
        public boolean isIterable() {
            return false;
        }

        /**
         * Indicates that an iterable contains unique elements.
         *
         * @return
         * {@code true} if the type is an iterable that contains unique
         * elements; {@code false}, otherwise.
         */
        public boolean isUnique() {
            return false;
        }

        /**
         * Returns the element type.
         *
         * @return
         * The element type, or {@code null} if the type is not an iterable.
         */
        public TypeDescriptor getElementType() {
            return null;
        }

        /**
         * Indicates that the type is a map.
         *
         * @return
         * {@code true} if the type is a map; {@code false}, otherwise.
         */
        public boolean isMap() {
            return false;
        }

        /**
         * Returns the key type.
         *
         * @return
         * The key type, or {@code null} if the type is not a map.
         */
        public TypeDescriptor getKeyType() {
            return null;
        }

        /**
         * Returns the value type.
         *
         * @return
         * The value type, or {@code null} if the type is not a map.
         */
        public TypeDescriptor getValueType() {
            return null;
        }
    }

    /**
     * Describes an iterable type.
     */
    public static class IterableTypeDescriptor extends TypeDescriptor {
        private TypeDescriptor elementType;
        private boolean unique;

        private IterableTypeDescriptor(TypeDescriptor elementType, boolean unique) {
            super(Iterable.class, true);

            this.elementType = elementType;
            this.unique = unique;
        }

        @Override
        public boolean isIterable() {
            return true;
        }

        @Override
        public boolean isUnique() {
            return unique;
        }

        @Override
        public TypeDescriptor getElementType() {
            return elementType;
        }
    }

    /**
     * Describes a map type.
     */
    public static class MapTypeDescriptor extends TypeDescriptor {
        private TypeDescriptor keyType;
        private TypeDescriptor valueType;

        private MapTypeDescriptor(TypeDescriptor keyType, TypeDescriptor valueType) {
            super(Map.class, true);

            this.keyType = keyType;
            this.valueType = valueType;
        }

        @Override
        public boolean isMap() {
            return true;
        }

        @Override
        public TypeDescriptor getKeyType() {
            return keyType;
        }

        @Override
        public TypeDescriptor getValueType() {
            return valueType;
        }
    }

    /**
     * Indicates that a field represents a service instance.
     */
    @Retention(RetentionPolicy.RUNTIME)
    @Target(ElementType.FIELD)
    public @interface Instance {
    }

    /**
     * Indicates that a service method may not immediately fulfill submitted
     * requests.
     */
    @Retention(RetentionPolicy.RUNTIME)
    @Target(ElementType.METHOD)
    public @interface Accepts {
    }

    /**
     * Indicates that a service method results in the creation of a resource.
     */
    @Retention(RetentionPolicy.RUNTIME)
    @Target(ElementType.METHOD)
    public @interface Creates {
    }

    private enum Verb {
        GET,
        POST,
        PUT,
        DELETE;

        boolean hasBody() {
            return (this == POST || this == PUT);
        }
    }

    private static class Resource {
        Map<String, Resource> resources = new TreeMap<>();
        Map<Verb, List<Method>> handlerLists = new TreeMap<>();

        static final Comparator<Method> handlerComparator;
        static {
            var nameComparator = Comparator.comparing(Method::getName);
            var parameterCountComparator = Comparator.comparing(Method::getParameterCount);

            handlerComparator = nameComparator.thenComparing(parameterCountComparator.reversed());
        }

        void sort() {
            for (var handlerList : handlerLists.values()) {
                handlerList.sort(handlerComparator);
            }
        }
    }

    private Resource root;
    private ServiceDescriptor serviceDescriptor;

    /**
     * JSON MIME type.
     */
    public static final String APPLICATION_JSON = "application/json";

    /**
     * XML MIME type.
     */
    public static final String TEXT_XML = "text/xml";

    /**
     * HTML MIME type.
     */
    public static final String TEXT_HTML = "text/html";

    /**
     * CSV MIME type.
     */
    public static final String TEXT_CSV = "text/csv";

    /**
     * Plain text MIME type.
     */
    public static final String TEXT_PLAIN = "text/plain";

    private static final String KEY_PLACEHOLDER = "?";

    private static final String APPLICATION_X_WWW_FORM_URLENCODED = "application/x-www-form-urlencoded";
    private static final String MULTIPART_FORM_DATA = "multipart/form-data";

    private static final ThreadLocal<Connection> connection = new ThreadLocal<>();

    private static final ThreadLocal<HttpServletRequest> request = new ThreadLocal<>();
    private static final ThreadLocal<HttpServletResponse> response = new ThreadLocal<>();

    private static final Map<Class<? extends WebService>, WebService> instances = synchronizedMapOf(new HashMap<>());

    /**
     * Returns a service instance.
     *
     * @param <T>
     * The service type.
     *
     * @param type
     * The service type.
     *
     * @return
     * The service instance, or {@code null} if no service of the given type
     * exists.
     */
    @SuppressWarnings("unchecked")
    public static <T extends WebService> T getInstance(Class<T> type) {
        return (T)instances.get(type);
    }

    /**
     * Returns all active service instances.
     *
     * @return
     * All active service instances.
     */
    public static Collection<WebService> getAll() {
        return immutableMapOf(instances).values();
    }

    @Override
    public void init() throws ServletException {
        var type = getClass();

        var webServlet = type.getAnnotation(WebServlet.class);

        if (webServlet == null) {
            throw new ServletException("Missing web servlet annotation.");
        }

        var urlPattern = firstOf(iterableOf(webServlet.urlPatterns()));

        if (urlPattern == null) {
            throw new ServletException("Missing URL pattern.");
        }

        if (!(urlPattern.startsWith("/") && urlPattern.endsWith("/*"))) {
            throw new ServletException("Invalid URL pattern.");
        }

        var path = urlPattern.substring(0, urlPattern.length() - 2);

        root = new Resource();

        var methods = type.getMethods();

        for (var i = 0; i < methods.length; i++) {
            var method = methods[i];

            var requestMethod = method.getAnnotation(RequestMethod.class);

            if (requestMethod == null) {
                continue;
            }

            var verb = Verb.valueOf(requestMethod.value().toUpperCase());

            var resource = root;

            var n = 0;

            var resourcePath = method.getAnnotation(ResourcePath.class);

            if (resourcePath != null) {
                var components = resourcePath.value().split("/");

                for (var j = 0; j < components.length; j++) {
                    var component = components[j];

                    if (component.isEmpty()) {
                        throw new ServletException("Invalid resource path.");
                    }

                    resource = resource.resources.computeIfAbsent(component, key -> new Resource());

                    if (component.equals(KEY_PLACEHOLDER)) {
                        n++;
                    }
                }
            }

            if (verb.hasBody()) {
                n++;
            }

            if (method.getParameterCount() < n) {
                throw new ServletException("Invalid parameter count.");
            }

            resource.handlerLists.computeIfAbsent(verb, key -> new LinkedList<>()).add(method);
        }

        serviceDescriptor = new ServiceDescriptor(path, type);

        describeResource(path, root);

        instances.put(type, this);
    }

    @Override
    protected void service(HttpServletRequest request, HttpServletResponse response) throws ServletException, IOException {
        try (var connection = openConnection()) {
            if (connection != null) {
                connection.setAutoCommit(false);
            }

            setConnection(connection);

            try {
                try {
                    process(request, response);
                } catch (Exception exception) {
                    if (connection != null) {
                        connection.rollback();
                    }

                    log(exception.getMessage(), exception);

                    throw exception;
                }

                if (connection != null) {
                    if (response.getStatus() / 100 == 2) {
                        connection.commit();
                    } else {
                        connection.rollback();
                    }
                }
            } finally {
                if (connection != null) {
                    connection.setAutoCommit(true);
                }
            }
        } catch (SQLException exception) {
            throw new ServletException(exception);
        } finally {
            setConnection(null);
        }
    }

    /**
     * Opens a database connection.
     *
     * @return
     * A database connection, or {@code null} if the service does not require a
     * database connection.
     */
    protected Connection openConnection() throws SQLException {
        return null;
    }

    /**
     * Processes a service request.
     *
     * @param request
     * The servlet request.
     *
     * @param response
     * The servlet response.
     *
     * @throws IOException
     * If an I/O error occurs while processing the request.
     */
    protected void process(HttpServletRequest request, HttpServletResponse response) throws IOException {
        var verb = Verb.valueOf(request.getMethod().toUpperCase());

        var resource = root;

        var keys = new ArrayList<String>();

        var pathInfo = request.getPathInfo();

        if (pathInfo != null) {
            var components = pathInfo.split("/");

            for (var i = 1; i < components.length; i++) {
                var component = components[i];

                var child = resource.resources.get(component);

                if (child == null) {
                    child = resource.resources.get(KEY_PLACEHOLDER);

                    if (child == null) {
                        response.setStatus(HttpServletResponse.SC_METHOD_NOT_ALLOWED);
                        return;
                    }

                    keys.add(component);
                }

                resource = child;
            }
        }

        var handlerList = resource.handlerLists.get(verb);

        if (handlerList == null) {
            response.setStatus(HttpServletResponse.SC_METHOD_NOT_ALLOWED);
            return;
        }

        if (request.getCharacterEncoding() == null) {
            request.setCharacterEncoding(StandardCharsets.UTF_8.name());
        }

        var keyCount = keys.size();

        var contentType = map(request.getContentType(), value -> value.split(";")[0].trim().toLowerCase());

        var formData = contentType != null && (contentType.equals(APPLICATION_X_WWW_FORM_URLENCODED) || contentType.equals(MULTIPART_FORM_DATA));

        var handler = firstOf(filter(handlerList, where(Method::getParameters, parameters -> {
            var n = parameters.length;

            if (verb.hasBody()) {
                n--;
            }

            if (formData) {
                return parameters[n].getType() != Void.class;
            } else {
                var parameterNames = setOf(limit(mapAll(skip(iterableOf(parameters), keyCount),
                    parameter -> coalesce(map(parameter.getAnnotation(Name.class), Name::value), parameter::getName)),
                    n - keyCount
                ));

                return parameterNames.containsAll(request.getParameterMap().keySet());
            }
        })));

        if (handler == null) {
            response.setStatus(HttpServletResponse.SC_METHOD_NOT_ALLOWED);
            return;
        }

        var parameters = handler.getParameters();

        var n = parameters.length;

        var arguments = new Object[n];

        if (verb.hasBody()) {
            n--;
        }

        var parts = new HashMap<String, List<Path>>();

        try {
            try {
                for (var i = 0; i < keyCount; i++) {
                    arguments[i] = BeanAdapter.coerce(keys.get(i), parameters[i].getType());
                }

                var parameterMap = request.getParameterMap();

                if (formData) {
                    if (contentType.equals(MULTIPART_FORM_DATA)) {
                        for (var part : filter(request.getParts(), whereNotNull(Part::getSubmittedFileName))) {
                            var name = part.getName();

                            var path = Files.createTempFile(null, null);

                            part.write(path.toString());

                            parts.computeIfAbsent(name, key -> new LinkedList<>()).add(path);
                        }
                    }

                    var bodyType = parameters[n].getType();

                    var map = new HashMap<String, Object>();

                    for (var entry : BeanAdapter.getProperties(bodyType).entrySet()) {
                        var name = entry.getKey();
                        var accessor = entry.getValue().getAccessor();

                        var values = coalesce(map(parameterMap.get(name), Arrays::asList), () -> coalesce(parts.get(name), () -> emptyListOf(Object.class)));

                        if (Collection.class.isAssignableFrom(accessor.getReturnType())) {
                            map.put(name, values);
                        } else {
                            map.put(name, firstOf(values));
                        }
                    }

                    arguments[n] = BeanAdapter.coerce(map, bodyType);
                } else {
                    for (var i = keyCount; i < n; i++) {
                        var parameter = parameters[i];

                        var name = coalesce(map(parameter.getAnnotation(Name.class), Name::value), parameter::getName);
                        var type = parameter.getType();

                        var values = coalesce(map(parameterMap.get(name), Arrays::asList), () -> emptyListOf(String.class));

                        Object argument;
                        if (type.isArray()) {
                            argument = BeanAdapter.coerce(values, type);
                        } else if (Collection.class.isAssignableFrom(type)) {
                            argument = BeanAdapter.coerceGeneric(values, parameter.getParameterizedType());
                        } else {
                            var value = firstOf(values);

                            if (parameter.getAnnotation(Required.class) != null && value == null) {
                                throw new IllegalArgumentException(String.format("Parameter \"%s\" is required.", parameter.getName()));
                            }

                            argument = BeanAdapter.coerce(value, type);
                        }

                        arguments[i] = argument;
                    }

                    if (n < parameters.length) {
                        var type = parameters[n].getParameterizedType();

                        if (type != Void.class) {
                            try {
                                arguments[n] = decodeBody(request, type);
                            } catch (IOException exception) {
                                throw new UnsupportedOperationException(exception);
                            }
                        }
                    }
                }
            } catch (Exception exception) {
                response.setStatus(HttpServletResponse.SC_FORBIDDEN);

                reportError(response, exception);

                return;
            }

            WebService.request.set(request);
            WebService.response.set(response);

            Object result;
            try {
                try {
                    result = handler.invoke(this, arguments);
                } finally {
                    WebService.request.remove();
                    WebService.response.remove();
                }
            } catch (IllegalAccessException | InvocationTargetException exception) {
                var cause = exception.getCause();

                if (response.isCommitted()) {
                    if (cause != null) {
                        log(cause.getMessage(), cause);
                    }

                    return;
                }

                int status;
                if (cause instanceof IllegalArgumentException || cause instanceof UnsupportedOperationException) {
                    status = HttpServletResponse.SC_FORBIDDEN;
                } else if (cause instanceof NoSuchElementException) {
                    status = HttpServletResponse.SC_NOT_FOUND;
                } else if (cause instanceof IllegalStateException) {
                    status = HttpServletResponse.SC_CONFLICT;
                } else {
                    status = HttpServletResponse.SC_INTERNAL_SERVER_ERROR;
                }

                response.setStatus(status);

                reportError(response, cause);

                return;
            }

            if (response.isCommitted()) {
                return;
            }

            if (result != null) {
                if (handler.getAnnotation(Accepts.class) != null) {
                    response.setStatus(HttpServletResponse.SC_ACCEPTED);
                } else if (handler.getAnnotation(Creates.class) != null) {
                    response.setStatus(HttpServletResponse.SC_CREATED);
                } else {
                    response.setStatus(HttpServletResponse.SC_OK);
                }

                try {
                    encodeResult(request, response, result);
                } catch (Exception exception) {
                    log(exception.getMessage(), exception);
                }
            } else {
                var returnType = handler.getReturnType();

                if (returnType == Void.TYPE) {
                    response.setStatus(HttpServletResponse.SC_NO_CONTENT);
                } else {
                    response.setStatus(HttpServletResponse.SC_NOT_FOUND);
                }
            }
        } finally {
            for (var paths : parts.values()) {
                for (var path : paths) {
                    Files.deleteIfExists(path);
                }
            }
        }
    }

    /**
     * Returns the database connection.
     *
     * @return
     * The database connection, or {@code null} if a database connection has
     * not been established.
     */
    protected static Connection getConnection() {
        return connection.get();
    }

    /**
     * Sets the database connection.
     *
     * @param connection
     * The database connection.
     */
    protected static void setConnection(Connection connection) {
        if (connection != null) {
            WebService.connection.set(connection);
        } else {
            WebService.connection.remove();
        }
    }

    /**
     * Returns the servlet request.
     *
     * @return
     * The servlet request.
     */
    protected static HttpServletRequest getRequest() {
        return request.get();
    }

    /**
     * Returns the servlet response.
     *
     * @return
     * The servlet response.
     */
    protected static HttpServletResponse getResponse() {
        return response.get();
    }

    /**
     * Decodes the body of a service request.
     *
     * @param request
     * The servlet request.
     *
     * @param type
     * The body type.
     *
     * @return
     * The decoded body.
     *
     * @throws IOException
     * If an error occurs while decoding the body.
     */
    protected Object decodeBody(HttpServletRequest request, Type type) throws IOException {
        if (type == Document.class) {
            var documentBuilder = ElementAdapter.newDocumentBuilder();

            try {
                return documentBuilder.parse(request.getInputStream());
            } catch (SAXException exception) {
                throw new IOException(exception);
            }
        } else {
            var jsonDecoder = new JSONDecoder();

            if (type instanceof ParameterizedType parameterizedType && parameterizedType.getRawType() == Iterable.class) {
                return BeanAdapter.coerceGeneric(jsonDecoder.iterate(request.getInputStream()), type);
            } else {
                return BeanAdapter.coerceGeneric(jsonDecoder.read(request.getInputStream()), type);
            }
        }
    }

    /**
     * Encodes the result of a service operation.
     *
     * @param request
     * The servlet request.
     *
     * @param response
     * The servlet response.
     *
     * @param result
     * The value to encode.
     *
     * @throws IOException
     * If an error occurs while encoding the result.
     */
    protected void encodeResult(HttpServletRequest request, HttpServletResponse response, Object result) throws IOException {
        if (result instanceof Document document) {
            response.setContentType(TEXT_XML);

            var transformer = ElementAdapter.newTransformer();

            try {
                transformer.transform(new DOMSource(document), new StreamResult(response.getOutputStream()));
            } catch (TransformerException exception) {
                throw new IOException(exception);
            }
        } else {
            response.setContentType(APPLICATION_JSON);

            var jsonEncoder = new JSONEncoder(isCompact());

            jsonEncoder.write(result, response.getOutputStream());
        }
    }

    /**
     * Enables compact output.
     *
     * {@code true} if compact output is enabled; {@code false}, otherwise.
     */
    protected boolean isCompact() {
        return false;
    }

    /**
     * Reports an error.
     *
     * @param response
     * The servlet response.
     *
     * @param cause
     * The cause of the error.
     */
    protected void reportError(HttpServletResponse response, Throwable cause) throws IOException {
        var message = map(cause, Throwable::getMessage);

        if (message != null) {
            response.setContentType(TEXT_PLAIN);

            var textEncoder = new TextEncoder();

            textEncoder.write(message, response.getOutputStream());
        }
    }

    /**
     * Returns the service descriptor.
     *
     * @return
     * The service descriptor.
     */
    public ServiceDescriptor getServiceDescriptor() {
        return serviceDescriptor;
    }

    private void describeResource(String path, Resource resource) {
        resource.sort();

        if (!resource.handlerLists.isEmpty()) {
            var endpoint = new EndpointDescriptor(path);

            var keyCount = 0;

            var components = path.split("/");

            for (var j = 0; j < components.length; j++) {
                if (components[j].equals(KEY_PLACEHOLDER)) {
                    keyCount++;
                }
            }

            for (var entry : resource.handlerLists.entrySet()) {
                for (var handler : entry.getValue()) {
                    var verb = entry.getKey();

                    var operation = new OperationDescriptor(verb.toString(), handler);

                    operation.produces = describeGenericType(handler.getGenericReturnType());

                    var parameters = handler.getParameters();

                    var n = parameters.length;

                    if (verb.hasBody()) {
                        n--;
                    }

                    for (var i = 0; i < parameters.length; i++) {
                        var parameter = parameters[i];

                        var parameterDescriptor = new ParameterDescriptor(parameter);

                        if (i < keyCount) {
                            parameterDescriptor.required = true;

                            operation.pathParameters.add(parameterDescriptor);
                        } else if (i < n) {
                            parameterDescriptor.required = parameter.getAnnotation(Required.class) != null;

                            operation.queryParameters.add(parameterDescriptor);
                        } else {
                            parameterDescriptor.required = parameter.getType() != Void.class;

                            operation.bodyParameter = parameterDescriptor;
                        }

                        parameterDescriptor.type = describeGenericType(parameter.getParameterizedType());
                    }

                    endpoint.operations.add(operation);
                }
            }

            serviceDescriptor.endpoints.add(endpoint);
        }

        for (var entry : resource.resources.entrySet()) {
            describeResource(String.format("%s/%s", path, entry.getKey()), entry.getValue());
        }
    }

    private TypeDescriptor describeGenericType(Type type) {
        return switch (type) {
            case Class<?> rawType -> describeRawType(rawType);
            case ParameterizedType parameterizedType -> {
                var rawType = (Class<?>)parameterizedType.getRawType();
                var actualTypeArguments = parameterizedType.getActualTypeArguments();

                if (Iterable.class.isAssignableFrom(rawType)) {
                    var elementType = actualTypeArguments[0];

                    boolean unique;
                    if (rawType == Iterable.class || rawType == List.class) {
                        unique = false;
                    } else if (rawType == Set.class || rawType == SequencedSet.class || rawType == SortedSet.class) {
                        unique = true;
                    } else {
                        throw new IllegalStateException("Unsupported iterable type.");
                    }

                    yield new IterableTypeDescriptor(describeGenericType(elementType), unique);
                } else if (rawType == Map.class || rawType == SequencedMap.class || rawType == SortedMap.class) {
                    var keyType = actualTypeArguments[0];
                    var valueType = actualTypeArguments[1];

                    yield new MapTypeDescriptor(describeGenericType(keyType), describeGenericType(valueType));
                } else {
                    throw new IllegalStateException("Unsupported parameterized type.");
                }
            }
            case null, default -> throw new IllegalArgumentException();
        };
    }

    private TypeDescriptor describeRawType(Class<?> type) {
        if (type.isPrimitive()
            || type == Object.class
            || type == Number.class
            || type == Byte.class
            || type == Short.class
            || type == Integer.class
            || type == Long.class
            || type == Float.class
            || type == Double.class
            || type == Boolean.class
            || type == Character.class
            || type == CharSequence.class
            || type == String.class
            || type == Instant.class
            || type == LocalDate.class
            || type == LocalTime.class
            || type == LocalDateTime.class
            || type == Duration.class
            || type == Period.class
            || type == UUID.class
            || type == Path.class
            || type == Document.class
            || type == Void.class) {
            return new TypeDescriptor(type, true);
        } else if (type.isArray()) {
            return new IterableTypeDescriptor(describeRawType(type.getComponentType()), false);
        } else if (type.isEnum()) {
            return describeEnumeration(type);
        } else {
            return describeStructure(type);
        }
    }

    private TypeDescriptor describeEnumeration(Class<?> type) {
        if (!serviceDescriptor.enumerations.containsKey(type)) {
            var enumeration = new EnumerationDescriptor(type);

            serviceDescriptor.enumerations.put(type, enumeration);

            var fields = type.getDeclaredFields();

            for (var i = 0; i < fields.length; i++) {
                var field = fields[i];

                if (!field.isEnumConstant()) {
                    continue;
                }

                enumeration.values.add(new ConstantDescriptor(field));
            }
        }

        return new TypeDescriptor(type, false);
    }

    private TypeDescriptor describeStructure(Class<?> type) {
        if (Number.class.isAssignableFrom(type)
            || CharSequence.class.isAssignableFrom(type)
            || Iterable.class.isAssignableFrom(type)
            || Map.class.isAssignableFrom(type)) {
            throw new IllegalStateException("Unsupported type.");
        }

        if (!serviceDescriptor.structures.containsKey(type)) {
            var structure = new StructureDescriptor(type);

            serviceDescriptor.structures.put(type, structure);

            if (structure.concrete) {
                var baseType = type.getSuperclass();

                if (baseType != Object.class && baseType != Record.class) {
                    structure.supertypes.add(describeRawType(baseType));
                }
            } else {
                var interfaces = type.getInterfaces();

                for (var i = 0; i < interfaces.length; i++) {
                    structure.supertypes.add(describeRawType(interfaces[i]));
                }
            }

            for (var entry : BeanAdapter.getProperties(type).entrySet()) {
                var name = entry.getKey();
                var property = entry.getValue();

                var identifier = property.getName();
                var accessor = property.getAccessor();

                if (accessor.getDeclaringClass() != type || isOverride(accessor, type)) {
                    continue;
                }

                var propertyDescriptor = new PropertyDescriptor(name, identifier, accessor);

                propertyDescriptor.type = describeGenericType(accessor.getGenericReturnType());

                structure.properties.add(propertyDescriptor);
            }
        }

        return new TypeDescriptor(type, false);
    }

    private static boolean isOverride(Method accessor, Class<?> type) {
        if (type == null) {
            return false;
        }

        if (isOverride(accessor, type.getSuperclass())) {
            return true;
        }

        var interfaces = type.getInterfaces();

        for (var i = 0; i < interfaces.length; i++) {
            if (isOverride(accessor, interfaces[i])) {
                return true;
            }
        }

        if (accessor.getDeclaringClass() != type) {
            try {
                var declaredMethod = type.getDeclaredMethod(accessor.getName(), accessor.getParameterTypes());

                return Modifier.isPublic(declaredMethod.getModifiers());
            } catch (NoSuchMethodException exception) {
                return false;
            }
        } else {
            return false;
        }
    }
}
