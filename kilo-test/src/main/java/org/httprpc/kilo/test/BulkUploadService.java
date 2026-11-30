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

import jakarta.servlet.annotation.WebServlet;
import org.httprpc.kilo.beans.BeanAdapter;
import org.httprpc.kilo.io.CSVDecoder;
import org.httprpc.kilo.sql.QueryBuilder;
import org.httprpc.kilo.web.RequestMethod;
import org.httprpc.kilo.web.ResourcePath;

import java.io.IOException;
import java.sql.SQLException;

import static org.httprpc.kilo.util.Iterables.*;

@WebServlet(urlPatterns = "/bulk-upload/*", loadOnStartup = 0)
public class BulkUploadService extends AbstractDatabaseService {
    private static final int BATCH_SIZE = 5000;

    @Override
    protected String getDataSourceName() {
        return DEMO_DB;
    }

    @RequestMethod("POST")
    @ResourcePath("json")
    public int uploadJSON(Iterable<Row> rows) throws SQLException {
        var queryBuilder = QueryBuilder.insert(Row.class);

        var i = 0;

        try (var statement = queryBuilder.prepare(getConnection())) {
            for (var row : rows) {
                queryBuilder.addBatch(statement, new BeanAdapter(row));

                if (++i % BATCH_SIZE == 0) {
                    statement.executeBatch();
                }
            }

            statement.executeBatch();
        }

        return i;
    }

    @RequestMethod("POST")
    @ResourcePath("csv")
    public int uploadCSV(Void body) throws IOException, SQLException {
        var queryBuilder = QueryBuilder.insert(Row.class);

        var i = 0;

        try (var statement = queryBuilder.prepare(getConnection())) {
            var csvDecoder = new CSVDecoder();

            for (var row : mapAll(csvDecoder.iterate(getRequest().getReader()), BeanAdapter.toType(Row.class))) {
                queryBuilder.addBatch(statement, new BeanAdapter(row));

                if (++i % BATCH_SIZE == 0) {
                    statement.executeBatch();
                }
            }

            statement.executeBatch();
        }

        return i;
    }
}
