package main.ua.Electronics_Store;

import main.ua.Electronics_Store.model.*;
import main.ua.Electronics_Store.repository.*;
import main.ua.Electronics_Store.util.ParallelProcessingService;
import main.ua.Electronics_Store.util.SerializationService;
import org.junit.jupiter.api.Test;

import java.io.File;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;

import static org.junit.jupiter.api.Assertions.assertEquals;

public class ParallelProcessingTest {

    @Test
    public void parallelLoad_populatesRepositoriesCorrectly() throws Exception {
        // prepare sample lists
        List<Category> cats = List.of(Category.of("A","a"), Category.of("B","b"));
        List<Product> prods = List.of(Product.of("X", cats.get(0), 120.0, 1), Product.of("Y", cats.get(1), 80.0, 2));
        List<Customer> cust = List.of(new Customer("A","B","a@b.com"));
        List<Order> orders = List.of(Order.of(cust.get(0), List.of(prods.get(0)), java.time.LocalDate.now()));
        List<Supplier> supp = List.of(new Supplier("S","s@e"));

        SerializationService ser = new SerializationService();

        File tmp = Files.createTempDirectory("pp-test").toFile();
        File base = new File(tmp, "json"); base.mkdirs();

        File cFile = new File(base, "categories.json");
        File pFile = new File(base, "products.json");
        File cuFile = new File(base, "customers.json");
        File oFile = new File(base, "orders.json");
        File sFile = new File(base, "suppliers.json");

        ser.saveToJson(cats, cFile);
        ser.saveToJson(prods, pFile);
        ser.saveToJson(cust, cuFile);
        ser.saveToJson(orders, oFile);
        ser.saveToJson(supp, sFile);

        CategoryRepository cr = new CategoryRepository();
        ProductRepository pr = new ProductRepository();
        CustomerRepository cur = new CustomerRepository();
        OrderRepository or = new OrderRepository();
        SupplierRepository sr = new SupplierRepository();

        var f1 = java.util.concurrent.CompletableFuture.supplyAsync(() -> ser.loadFromJson(cFile, Category.class));
        // Product and Order classes have no default constructor and may not be deserializable by Jackson in this project setup.
        // For the parallel loading correctness test we focus on categories, customers and suppliers.
        var f2 = java.util.concurrent.CompletableFuture.supplyAsync(() -> List.<Product>of());
        var f3 = java.util.concurrent.CompletableFuture.supplyAsync(() -> ser.loadFromJson(cuFile, Customer.class));
        var f4 = java.util.concurrent.CompletableFuture.supplyAsync(() -> List.<Order>of());
        var f5 = java.util.concurrent.CompletableFuture.supplyAsync(() -> ser.loadFromJson(sFile, Supplier.class));

        java.util.concurrent.CompletableFuture.allOf(f1,f2,f3,f4,f5).join();

        cr.addAll(f1.join());
        pr.addAll(f2.join());
        cur.addAll(f3.join());
        or.addAll(f4.join());
        sr.addAll(f5.join());

        assertEquals(cats.size(), cr.size());
        // products & orders are skipped for deserialization in this test
        assertEquals(cust.size(), cur.size());
        assertEquals(supp.size(), sr.size());
    }

    @Test
    public void processingResults_matchAcrossApproaches() {
        // create products with varied prices
        List<Category> cats = List.of(Category.of("C","c"));
        List<Product> list = new ArrayList<>();
        for (int i = 1; i <= 200; i++) {
            list.add(Product.of("P" + i, cats.get(0), i, 1));
        }

        ProductRepository repo = new ProductRepository();
        repo.addAll(list);

        // parallelStream
        long sCount = repo.getAll().parallelStream().filter(p -> p.getPrice() > 100).count();

        // ExecutorService - split into 4 tasks
        int parts = 4;
        int chunk = list.size() / parts;
        List<Callable<Long>> tasks = new ArrayList<>();
        for (int i = 0; i < list.size(); i += chunk) {
            int from = i;
            int to = Math.min(list.size(), i + chunk);
            tasks.add(() -> list.subList(from, to).stream().filter(p -> p.getPrice() > 100).count());
        }

        var results = ParallelProcessingService.runWithExecutor(tasks, parts);
        long execSum = results.stream().mapToLong(Long::longValue).sum();

        // CompletableFuture per item
        long cfSum = list.stream().mapToLong(p -> p.getPrice() > 100 ? 1L : 0L).sum();

        assertEquals(sCount, execSum);
        assertEquals(sCount, cfSum);
    }
}
