package main.ua.Electronics_Store.example;

import main.ua.Electronics_Store.model.*;
import main.ua.Electronics_Store.repository.*;

import java.time.LocalDate;
import java.util.List;
import java.util.Properties;
import java.io.InputStream;
import java.io.File;
import java.util.stream.Collectors;
import main.ua.Electronics_Store.util.SerializationService;
import main.ua.Electronics_Store.util.ParallelProcessingService;
import main.ua.Electronics_Store.model.DataContainer;

public class Main {
    public static void main(String[] args) {
        System.out.println("Demo: Stream API & specialized repositories\n");

        // Load config
        Properties cfg = new Properties();
        try (InputStream is = Main.class.getClassLoader().getResourceAsStream("config.properties")) {
            if (is != null) cfg.load(is);
        } catch (Exception e) {
            System.out.println("Failed to load config.properties: " + e.getMessage());
        }

        String jsonPath = cfg.getProperty("json.file", "output/data.json");
        String yamlPath = cfg.getProperty("yaml.file", "output/data.yaml");
        int genCount = Integer.parseInt(cfg.getProperty("generate.count", "10"));


        // --- Setup repositories ---
        CategoryRepository categoryRepo = new CategoryRepository();
        ProductRepository productRepo = new ProductRepository();
        CustomerRepository customerRepo = new CustomerRepository();
        OrderRepository orderRepo = new OrderRepository();
        SupplierRepository supplierRepo = new SupplierRepository();

        // --- Create some entities ---
        Category electronics = Category.of("Electronics", "Devices and gadgets");
        Category home = Category.of("Home", "Home appliances");
        Category toys = Category.of("Toys", "Toys and games for kids");

        categoryRepo.add(electronics);
        categoryRepo.add(home);
        categoryRepo.add(toys);

        Product p1 = Product.of("Smartphone", electronics, 699.99, 50);
        Product p2 = Product.of("Laptop", electronics, 1299.0, 20);
        Product p3 = Product.of("Vacuum", home, 199.0, 15);
        Product p4 = Product.of("Toy Car", toys, 19.99, 100);

        productRepo.add(p1);
        productRepo.add(p2);
        productRepo.add(p3);
        productRepo.add(p4);

        Customer anna = new Customer("Anna", "Petrenko", "anna.petrenko@gmail.com");
        Customer ivan = new Customer("Ivan", "Kovalenko", "ivan.kovalenko@gmail.com");

        customerRepo.add(anna);
        customerRepo.add(ivan);

        // Orders
        Order o1 = Order.of(anna, List.of(p1, p4), LocalDate.of(2025, 11, 1));
        Order o2 = Order.of(ivan, List.of(p2, p3), LocalDate.of(2025, 11, 5));

        orderRepo.add(o1);
        orderRepo.add(o2);

        // Suppliers
        Supplier s1 = new Supplier("ElectroCo", "support@electroco.example");
        Supplier s2 = new Supplier("HomeGoods", "contact@homegoods.example");
        supplierRepo.add(s1);
        supplierRepo.add(s2);

        // --- Serialization demo ---
        SerializationService ser = new SerializationService();

        DataContainer container = new DataContainer(
                categoryRepo.getAll(),
                productRepo.getAll(),
                customerRepo.getAll(),
                orderRepo.getAll(),
                supplierRepo.getAll()
        );

        // Persist each collection into separate files (JSON + YAML) for parallel loading demo
        File baseJsonDir = new File("output/json");
        File baseYamlDir = new File("output/yaml");

        File categoriesJson = new File(baseJsonDir, "categories.json");
        File productsJson = new File(baseJsonDir, "products.json");
        File customersJson = new File(baseJsonDir, "customers.json");
        File ordersJson = new File(baseJsonDir, "orders.json");
        File suppliersJson = new File(baseJsonDir, "suppliers.json");

        File containerJson = new File(jsonPath);

        try {
            ser.saveToJson(container.getCategories(), categoriesJson);
            ser.saveToJson(container.getProducts(), productsJson);
            ser.saveToJson(container.getCustomers(), customersJson);
            ser.saveToJson(container.getOrders(), ordersJson);
            ser.saveToJson(container.getSuppliers(), suppliersJson);

            // also save whole container to demonstrate object-level serialization
            ser.saveObjectToJson(container, containerJson);
        } catch (Exception e) {
            System.out.println("Serialization failed: " + e.getMessage());
        }

        // --- Parallel load demo ---
        System.out.println("\n--- Parallel loading into repos (CompletableFuture) ---");

        CategoryRepository loadedCats = new CategoryRepository();
        ProductRepository loadedProds = new ProductRepository();
        CustomerRepository loadedCust = new CustomerRepository();
        OrderRepository loadedOrders = new OrderRepository();
        SupplierRepository loadedSuppliers = new SupplierRepository();

        var cpuCount = Runtime.getRuntime().availableProcessors();

        var fCats = java.util.concurrent.CompletableFuture.supplyAsync(() -> ser.loadFromJson(categoriesJson, Category.class));
        var fProds = java.util.concurrent.CompletableFuture.supplyAsync(() -> ser.loadFromJson(productsJson, Product.class));
        var fCust = java.util.concurrent.CompletableFuture.supplyAsync(() -> ser.loadFromJson(customersJson, Customer.class));
        var fOrders = java.util.concurrent.CompletableFuture.supplyAsync(() -> ser.loadFromJson(ordersJson, Order.class));
        var fSuppliers = java.util.concurrent.CompletableFuture.supplyAsync(() -> ser.loadFromJson(suppliersJson, Supplier.class));

        var combined = java.util.concurrent.CompletableFuture.allOf(fCats, fProds, fCust, fOrders, fSuppliers)
                .thenApply(v -> {
                    List<Category> c = fCats.join();
                    List<Product> p = fProds.join();
                    List<Customer> cu = fCust.join();
                    List<Order> o = fOrders.join();
                    List<Supplier> s = fSuppliers.join();

                    // Add into repositories (repositories are thread-safe)
                    loadedCats.addAll(c);
                    loadedProds.addAll(p);
                    loadedCust.addAll(cu);
                    loadedOrders.addAll(o);
                    loadedSuppliers.addAll(s);

                    return null;
                });

        combined.join();

        System.out.println("Loaded categories: " + loadedCats.size());
        System.out.println("Loaded products: " + loadedProds.size());
        System.out.println("Loaded customers: " + loadedCust.size());
        System.out.println("Loaded orders: " + loadedOrders.size());
        System.out.println("Loaded suppliers: " + loadedSuppliers.size());

        // --- Parallel processing: compare parallelStream vs ExecutorService vs CompletableFuture ---
        System.out.println("\n--- Parallel processing comparison (count products > 100 price) ---");

        var prodsSnapshot = loadedProds.getAll();

        var rStream = ParallelProcessingService.timeSupplier(() -> prodsSnapshot.stream().filter(p -> p.getPrice() > 100).count());
        System.out.println("stream count=" + rStream.value() + " took " + rStream.millis() + "ms");

        var rParallel = ParallelProcessingService.timeSupplier(() -> prodsSnapshot.parallelStream().filter(p -> p.getPrice() > 100).count());
        System.out.println("parallelStream count=" + rParallel.value() + " took " + rParallel.millis() + "ms");

        // ExecutorService approach: split into tasks and sum
        int parts = Math.max(2, cpuCount);
        int chunk = Math.max(1, prodsSnapshot.size() / parts);
        List<java.util.concurrent.Callable<Long>> tasks = new java.util.ArrayList<>();
        for (int i = 0; i < prodsSnapshot.size(); i += chunk) {
            int from = i;
            int to = Math.min(prodsSnapshot.size(), i + chunk);
            tasks.add(() -> {
                long count = prodsSnapshot.subList(from, to).stream().filter(p -> p.getPrice() > 100).count();
                System.out.println("Task handled range [" + from + "," + to + "] => " + count);
                return count;
            });
        }

        var p3timed = ParallelProcessingService.timeSupplier(() -> {
            List<Long> partsRes = ParallelProcessingService.runWithExecutor(tasks, cpuCount);
            long sum = partsRes.stream().mapToLong(Long::longValue).sum();
            return sum;
        });

        System.out.println("ExecutorService count=" + p3timed.value() + " took " + p3timed.millis() + "ms");

        // CompletableFuture approach: async per-product count and combine
        var p4timed = ParallelProcessingService.timeSupplier(() -> {
            List<java.util.concurrent.CompletableFuture<Long>> futures = new java.util.ArrayList<>();
            for (var product : prodsSnapshot) {
                futures.add(java.util.concurrent.CompletableFuture.supplyAsync(() -> product.getPrice() > 100 ? 1L : 0L));
            }
            long total = futures.stream().mapToLong(f -> f.join()).sum();
            return total;
        });
        System.out.println("CompletableFuture per-item count=" + p4timed.value() + " took " + p4timed.millis() + "ms");

        // --- Demonstrate Stream searches ---
        System.out.println("Products in price range 100..800:");
        productRepo.findByPriceRange(100, 800).forEach(System.out::println);

        System.out.println("\nProducts containing 'toy' in name:");
        productRepo.findByNameContains("toy").forEach(System.out::println);

        System.out.println("\nCategories containing 'home' in description:");
        categoryRepo.findByDescriptionContains("home").forEach(System.out::println);

        System.out.println("\nAll product names from orders (flatMap + distinct):");
        orderRepo.allProductNamesFromOrders().forEach(System.out::println);

        // Terminal operations: collect, reduce, forEach
        System.out.println("\nAll product names collected:");
        List<String> names = productRepo.getAll().stream().map(Product::getName).collect(Collectors.toList());
        names.forEach(System.out::println);

        double totalValue = productRepo.getAll().stream().map(Product::getPrice).reduce(0.0, Double::sum);
        System.out.println("\nTotal products value (reduce): " + totalValue);

        // Performance: stream vs parallelStream (simple demonstration)
        List<Product> many = productRepo.getAll();
        int runs = 200_000; // increase amount of operations by repeating mapping

        long t1 = System.nanoTime();
        for (int i = 0; i < runs; i++) {
            many.stream().map(Product::getName).collect(Collectors.toList());
        }
        long dur1 = System.nanoTime() - t1;

        long t2 = System.nanoTime();
        for (int i = 0; i < runs; i++) {
            many.parallelStream().map(Product::getName).collect(Collectors.toList());
        }
        long dur2 = System.nanoTime() - t2;

        System.out.println("\nstream total ns: " + dur1 + ", parallelStream total ns: " + dur2);

        System.out.println("\nDone demo.");
    }
}
