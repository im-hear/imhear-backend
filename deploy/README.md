# imhear-dev 백엔드 배포

서울 리전의 기존 EC2 한 대와 `/opt/imhear/infra`를 사용한다. 이 저장소가 관리하는
배포 명령은 [stack.yaml](stack.yaml)의 SSM 문서에 있다. INFRA 변경은 별도로 검토하고 서버에 반영한다.
DB 마이그레이션, 회원 인증 활성화, 외부 트래픽 전환은 포함하지 않는다.
단일 컨테이너 교체 중에는 요청이 잠시 실패할 수 있다.

## 첫 설정

1. 서버에서 `mountpoint /data`, `sudo docker compose --profile backend ps`,
   `curl -fsS http://127.0.0.1:8080/actuator/health`를 확인한다.
   기존 BE가 정상이어야 교체한다. `.env`와 `backend.env` 권한은 600으로 유지한다.
   INFRA 안내대로 root Docker에 GHCR 읽기 권한을 설정한다. 만료 시 다시 로그인한다.
   서버의 Compose 파일과 환경 파일은 신뢰하는 관리자만 수정하도록 제한한다.
2. 스택 생성 전에 AWS 관리자가 IAM 고객 관리형 정책 `ImHear-Backend-CD-Boundary`를
   기본 경로에 만든다. 이 권한 경계에는 서울 리전의 `ImHear-DeployBackend` 문서와 대상 EC2
   인스턴스에 대한 `ssm:SendCommand`, 서울 리전의 `ssm:GetCommandInvocation`만 허용한다.
   대상 인스턴스를 바꿀 때는 권한 경계의 인스턴스 ARN도 확인한다.
   서울 CloudFormation에서 [stack.yaml](stack.yaml)로 `imhear-backend-cd` 스택을 만든다.
   `InstanceId`는 imhear-dev의 실제 ID다. IAM에 GitHub OIDC 공급자가 없을 때만
   `CreateGitHubProvider=true`로 설정한다. 기존 공급자의 audience는 `sts.amazonaws.com`이어야 한다.
   [GitHub OIDC 문서](https://docs.github.com/en/actions/how-tos/secure-your-work/security-harden-deployments/oidc-in-aws)에 따라
   조직과 저장소 ID가 포함된 main 전용 subject를 사용한다. 실제 조직의 subject 설정이 다르면
   정확한 값으로 조정한다. 와일드카드를 사용하지 않는다.
3. 인스턴스에 IAM 역할이 없다면 `CreateInstanceProfile=true`로 생성하고 스택 출력의
   InstanceProfile을 EC2에 연결한다. 기존 역할이 있으면 교체하지 말고 SSM 권한을 확인한다.
   스택은 EC2에 자동 연결되지 않는다. IAM 리소스와 변경 세트를 검토한 후 적용한다.
   SSM Agent가 실행 중이고 Systems Manager의 관리형 노드에서 Online인지 확인한다.
   SSM과 GHCR로 HTTPS 통신이 필요하다. 배포용 SSH 인바운드는 필요 없다.
4. GitHub 저장소의 Settings → Secrets and variables → Actions → Variables에서
   `BACKEND_DEPLOY_ROLE_ARN`에 RoleArn, `BACKEND_INSTANCE_ID`에 Target을 입력한다.
   검증 준비가 끝나면 `BACKEND_CD_ENABLED`를 `true`로 설정한다.
   AWS 장기 키, PEM, GHCR 토큰은 이 워크플로우에 넣지 않는다.
5. 배포 역할은 지정한 인스턴스와 문서에만 SendCommand를 허용한다. 결과 조회
   GetCommandInvocation은 서울 리전에서 리소스 *를 사용하므로 다른 명령에도 비밀값을 출력하지 않는다.
   main 보호와 워크플로우 리뷰를 유지한다. SSM 문서는 root로 실행된다.
   문서 변경은 별도 스택 업데이트 후 적용된다. main 병합만으로 문서가 바뀌지 않는다.

## 기동 대기 시간

INFRA 수동 배포와 동일하게 배포와 복구 모두 Compose에서 최대 240초를 기다린다.
외부 명령 제한은 260초다. SSM 실행 한도 840초 중 이미지 다운로드 240초와
교체·복구 각 260초를 합하면 760초다. 나머지 80초에는 사전 검사와 헬스 확인 등도 포함된다.

## 로컬 이미지 보관

새 이미지의 기동 확인과 `BACKEND_TAG` 저장이 모두 성공한 뒤에만 EC2의 백엔드 배포 태그를 정리한다.
현재와 직전 이미지 ID가 가진 태그는 전부 보존한다. 그 외 이미지의 40자리 소문자 커밋 SHA와
`rollback-<64자리 소문자 이미지 해시>` 태그만 제거한다. 수동 보관에는 이 패턴과 다른 태그를 쓴다.
동일 이미지 재배포와 실패한 배포에서는 정리를 건너뛴다. 실패 이미지가 쌓이거나 디스크가 가득 차면
[배포 트러블슈팅](troubleshooting.md)을 참고한다.

## 검증

- 로컬에서 `python3 -B -m unittest discover -s deploy -p test_deploy.py`로 명령을 모의 검증한다.
  `actionlint .github/workflows/ci.yml .github/workflows/cd.yml`과
  `cfn-lint -t deploy/stack.yaml -r ap-northeast-2`로 설정을 검사한다.
- 활성화 후 다음 main 병합에서 Actions의 publish → deploy → ec2와 출력된 SSM 명령 ID를 확인한다.
  현재 main이 바뀐 실행은 건너뛴다. 서버에서는 파일 잠금과 CI 실행 번호로 동시 실행과 지연된 이전 명령을 차단한다.
  동일 이미지면 재시작하지 않는다. 실행 번호는 같은 CI 워크플로우를 유지하는 동안 유효하다.
- 서버에서 아래 명령을 실행한다. revision이 머지 SHA이고 응답이 UP인지, 기존 데이터 컨테이너 ID가 유지됐는지 비교한다.

```bash
cd /opt/imhear/infra
sudo docker compose --profile backend ps -a
sudo docker inspect -f '{{index .Config.Labels "org.opencontainers.image.revision"}}' "$(sudo docker compose ps -q backend)"
curl -fsS http://127.0.0.1:8080/actuator/health
```

- 롤백 훈련은 별도 테스트 EC2와 별도 대상 설정에서 정상 버전을 먼저 기동한 뒤
  헬스 체크에 실패하는 테스트 이미지를 배포한다. 명령 실패, Rollback healthy 메시지,
  이전 이미지 ID와 UP 응답 복원을 모두 확인한다. 운영 중인 인스턴스에서는 고의 장애를 만들지 않는다.

## 장애 대응

이미지 다운로드 실패 시 기존 서버를 유지한다. 교체 직전 실행 이미지에 로컬 복구 태그를 붙인다.
교체나 헬스 체크가 실패하면 이 태그로 BE만 복구한다. 성공한 버전의 태그를 INFRA의
`.env`에 기록한다. 복구가 성공해도 배포 작업은 실패로 남는다. 복구 태그는 로컬 전용이다.

먼저 `BACKEND_CD_ENABLED=false`로 후속 배포를 막는다. Actions 취소나 시간 초과 시 SSM 명령이
계속 실행될 수 있으므로 해당 명령의 종료 여부를 먼저 확인한다. 서버가 강제 종료되거나 복구도 실패하면
아래 명령으로 직전 백업 이미지와 상태를 확인한다. 정상 서버를 교체하기 전 대상 태그를 검토한다.

```bash
cd /opt/imhear/infra
sudo docker compose --profile backend ps -a
previous=$(sudo cat /var/lib/imhear-backend/previous)
sudo docker image inspect --format '{{.Id}}' "$previous"
```

복구가 필요할 때만 `.env`의 BACKEND_TAG를 위 로컬 태그(콜론 뒤)로 변경하고 아래를 실행한다.
로컬 이미지가 삭제됐다면 검증된 이전 게시 SHA를 지정하고 먼저 `sudo docker compose pull backend`를 실행한다.

```bash
mountpoint /data &&
sudo docker compose up -d --no-deps --pull never --wait --wait-timeout 240 backend &&
curl -fsS http://127.0.0.1:8080/actuator/health
```

원인을 해결하고 정상 기동을 확인한 뒤 다시 활성화한다. 전체 데이터 서비스를 내리거나 .env를 재생성하지 않는다.
