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

import jakarta.servlet.ServletException;
import jakarta.servlet.annotation.WebServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.httprpc.kilo.Required;
import org.httprpc.kilo.beans.BeanAdapter;
import org.httprpc.kilo.io.CSVEncoder;
import org.httprpc.kilo.sql.QueryBuilder;
import org.httprpc.kilo.web.service.PageServlet;
import org.httprpc.kilo.web.service.WebService;

import javax.naming.Context;
import javax.naming.InitialContext;
import javax.naming.NamingException;
import javax.sql.DataSource;
import java.io.IOException;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.ResourceBundle;

import static org.httprpc.kilo.util.Collections.*;
import static org.httprpc.kilo.util.Iterables.*;

@WebServlet(urlPatterns = {"/pets/example.html", "/pets/example.csv"})
public class PetServlet extends PageServlet {
    private interface Parameters {
        @Required
        String getOwner();
    }

    private DataSource dataSource = null;

    @Override
    public void init() throws ServletException {
        super.init();

        try {
            var initialContext = new InitialContext();
            var environmentContext = (Context)initialContext.lookup("java:comp/env");

            dataSource = (DataSource)environmentContext.lookup(AbstractDatabaseService.DEMO_DB);
        } catch (NamingException exception) {
            throw new ServletException(exception);
        }
    }

    @Override
    protected Connection openConnection() throws SQLException {
        return dataSource.getConnection();
    }

    @Override
    protected Object execute() throws SQLException {
        var parameters = getParameters(Parameters.class);

        var owner = parameters.getOwner();

        var queryBuilder = QueryBuilder.select(Pet.class)
            .filterByForeignKey(Owner.class, "owner")
            .ordered(true);

        try (var statement = queryBuilder.prepare(getConnection());
            var results = queryBuilder.executeQuery(statement, mapOf(
                entry("owner", owner)
            ))) {
            return listOf(mapAll(results, BeanAdapter.toType(Pet.class)));
        }
    }

    @Override
    protected void encodeResult(HttpServletRequest request, HttpServletResponse response, Object result) throws IOException {
        var name = request.getServletPath().substring(1);

        if (name.endsWith(".html")) {
            super.encodeResult(request, response, result);
        } else if (name.endsWith(".csv")) {
            response.setContentType(WebService.TEXT_CSV);

            var csvEncoder = new CSVEncoder(listOf("name", "species", "sex", "birth", "death"));

            csvEncoder.setResourceBundle(ResourceBundle.getBundle(getClass().getName(), request.getLocale()));

            csvEncoder.write((Iterable<?>)result, response.getWriter());
        } else {
            throw new UnsupportedOperationException();
        }
    }
}
