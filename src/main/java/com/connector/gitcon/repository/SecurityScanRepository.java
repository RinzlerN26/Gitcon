package com.connector.gitcon.repository;

import com.connector.gitcon.entity.SecurityScan;
import com.connector.gitcon.entity.User;
import com.connector.gitcon.enums.ScanStatus;
import com.connector.gitcon.enums.ScannerType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

public interface SecurityScanRepository
                extends JpaRepository<SecurityScan, Long> {

        Optional<SecurityScan> findByScanId(String scanId);

        Optional<SecurityScan> findByScanIdAndUser_Id(String scanId, Integer userId);

        List<SecurityScan> findByOwnerAndRepositoryOrderByCreatedAtDesc(
                        String owner,
                        String repository);

        List<SecurityScan> findByOwnerAndRepositoryAndScanTypeOrderByCreatedAtDesc(
                        String owner,
                        String repository,
                        ScannerType scanType);

        List<SecurityScan> findByUser_IdOrderByCreatedAtDesc(
                        Integer userId);

        long countByUser(User user);

        @Modifying
        @Transactional
        @Query("UPDATE SecurityScan s SET s.status = :newStatus, s.completedAt = :time, s.errorMessage = :errorMessage WHERE s.status = :oldStatus")
        int changeStatus(ScanStatus oldStatus, ScanStatus newStatus, LocalDateTime time, String errorMessage);

        @Modifying
        @Transactional
        @Query("UPDATE SecurityScan s SET s.scannedFiles = :scannedFiles, s.totalFiles = :totalFiles WHERE s.scanId = :scanId")
        void updateProgress(String scanId, int scannedFiles, int totalFiles);
}