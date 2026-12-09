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

package org.httprpc.kilo.test;

import org.httprpc.kilo.Required;
import org.httprpc.kilo.web.RequestMethod;
import org.httprpc.kilo.web.ResourcePath;
import org.httprpc.kilo.web.ServicePath;
import org.httprpc.kilo.web.WebServiceProxy;
import org.w3c.dom.Document;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.SequencedSet;

import static org.httprpc.kilo.util.Iterables.*;

@ServicePath("test")
public interface TestServiceProxy {
    @RequestMethod("GET")
    TestService.Response testGet(@Required String string, List<String> strings,
        int number, SequencedSet<Integer> numbers,
        boolean flag) throws IOException;

    @RequestMethod("GET")
    @ResourcePath("a#/?/b*/?/c@/?/d=/?")
    Map<String, Object> testKeys(int a, String b, int c, String d) throws IOException;

    @RequestMethod("POST")
    @ResourcePath("foo/?/bar/?")
    Map<String, Object> testParameters(int x, int y, int a, int b, List<Double> values) throws IOException;

    @RequestMethod("POST")
    @ResourcePath("form-data")
    @WebServiceProxy.FormData(multipart = false)
    Map<String, Object> testFormDataPost(Map<String, Object> body) throws IOException;

    @RequestMethod("POST")
    @ResourcePath("form-data")
    @WebServiceProxy.FormData
    Map<String, Object> testFormDataPostMultipart(Map<String, Object> body) throws IOException;

    @RequestMethod("POST")
    @ResourcePath("xml")
    Document testXMLPost(int a, int b, Document document) throws IOException;

    @RequestMethod("PUT")
    @ResourcePath("?")
    int testEmptyPut(int id, CharSequence value, Void body) throws IOException;

    @RequestMethod("GET")
    @ResourcePath("headers")
    Map<String, String> testHeaders() throws IOException;

    @RequestMethod("GET")
    @ResourcePath("fibonacci")
    Iterable<Number> getFibonacciSequence(int count) throws IOException;

    default int getFibonacciSum(int count) throws IOException {
        return sumOf(getFibonacciSequence(count), Number::intValue);
    }
}
