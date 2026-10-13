package com.itproject.backend.service;

import com.itproject.backend.dto.BrandDto;
import com.itproject.backend.dto.CategoryTreeDto;
import com.itproject.backend.entity.CategoryGroup;
import com.itproject.backend.repository.CategoryGroupRepository;
import com.itproject.backend.repository.ProductRepository;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;

@Service
public class CategoryService {

    private final CategoryGroupRepository categoryGroupRepository;
    private final ProductRepository productRepository;

    public CategoryService(CategoryGroupRepository categoryGroupRepository, ProductRepository productRepository) {
        this.categoryGroupRepository = categoryGroupRepository;
        this.productRepository = productRepository;
    }

    public List<CategoryTreeDto> getCategoryTree() {
        List<CategoryGroup> all = categoryGroupRepository.findAllByOrderBySortOrderAsc();

        Map<String, Long> countsByCategory = productRepository.countByCategory().stream()
                .collect(Collectors.toMap(ProductRepository.CategoryCount::getCategory,
                        ProductRepository.CategoryCount::getCount));

        Map<Long, List<CategoryGroup>> childrenByParentId = all.stream()
                .filter(g -> g.getParentId() != null)
                .collect(Collectors.groupingBy(CategoryGroup::getParentId));

        return all.stream()
                .filter(g -> g.getParentId() == null)
                .map(root -> toDto(root, childrenByParentId, countsByCategory))
                .collect(Collectors.toList());
    }

    public List<BrandDto> getBrandsForCategory(String categoryKey) {
        List<String> categories = splitCategoryKey(categoryKey);
        return productRepository.countBrandsByCategories(categories).stream()
                .map(b -> new BrandDto(b.getBrand(), b.getCount()))
                .collect(Collectors.toList());
    }

    private CategoryTreeDto toDto(CategoryGroup node, Map<Long, List<CategoryGroup>> childrenByParentId,
                                   Map<String, Long> countsByCategory) {
        List<CategoryGroup> childGroups = childrenByParentId.getOrDefault(node.getId(), List.of());
        List<CategoryTreeDto> children = childGroups.stream()
                .map(child -> toDto(child, childrenByParentId, countsByCategory))
                .collect(Collectors.toList());

        long count;
        if (node.getCategoryKey() != null) {
            count = splitCategoryKey(node.getCategoryKey()).stream()
                    .mapToLong(key -> countsByCategory.getOrDefault(key, 0L))
                    .sum();
        } else {
            count = children.stream().mapToLong(CategoryTreeDto::getCount).sum();
        }

        return new CategoryTreeDto(node.getName(), node.getIcon(), count, node.getCategoryKey(),
                slugOf(node.getCategoryKey()), children);
    }

    /**
     * slug ของหน้าหมวด จาก category_key ตัวแรก: "Computer Hardware" -> "computer-hardware",
     * "Computer Set,Computer / PC" -> "computer-set"; ไม่มี key (หมวดแม่ เช่น "อุปกรณ์ทั้งหมด") -> null
     * ใช้ทั้งใน API หมวดหมู่ (frontend ทำลิงก์) และ sitemap.xml -> URL ตรงกันเสมอ
     */
    public static String slugOf(String categoryKey) {
        if (categoryKey == null || categoryKey.isBlank()) {
            return null;
        }
        String first = categoryKey.split(",")[0].trim().toLowerCase(Locale.ROOT);
        String slug = first.replaceAll("[^a-z0-9]+", "-").replaceAll("(^-+|-+$)", "");
        return slug.isEmpty() ? null : slug;
    }

    private List<String> splitCategoryKey(String categoryKey) {
        List<String> result = new ArrayList<>();
        for (String key : categoryKey.split(",")) {
            String trimmed = key.trim();
            if (!trimmed.isEmpty()) {
                result.add(trimmed);
            }
        }
        return result;
    }
}
